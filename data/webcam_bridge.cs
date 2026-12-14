using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Threading;

namespace HelloChatWebcamBridge
{
    class Program
    {
        private const int TargetWidth = 320;
        private const int TargetHeight = 240;
        private const long JpegQuality = 55L;
        private static volatile bool _running = true;

        [STAThread]
        static int Main(string[] args)
        {
            int deviceIndex = 0;
            if (args.Length > 0) int.TryParse(args[0], out deviceIndex);

            Console.CancelKeyPress += (s, e) => { _running = false; e.Cancel = true; };

            // Monitor stdin so if parent Java process dies/closes pipe, we exit cleanly
            Thread parentWatch = new Thread(() =>
            {
                try { while (Console.In.Read() != -1) { } } catch { }
                _running = false;
            });
            parentWatch.IsBackground = true;
            parentWatch.Start();

            try
            {
                RunDirectShowCapture(deviceIndex);
                return 0;
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("WEBCAM_ERR: " + ex.Message);
                return 1;
            }
        }

        private static void RunDirectShowCapture(int deviceIndex)
        {
            IBaseFilter captureFilter = CreateVideoCaptureFilter(deviceIndex);
            if (captureFilter == null)
            {
                throw new InvalidOperationException("No webcam device found.");
            }

            IGraphBuilder graph = (IGraphBuilder)new FilterGraph();
            ICaptureGraphBuilder2 captureGraph = (ICaptureGraphBuilder2)new CaptureGraphBuilder2();
            ISampleGrabber grabber = (ISampleGrabber)new SampleGrabber();
            IBaseFilter grabberFilter = (IBaseFilter)grabber;
            IBaseFilter nullRenderer = (IBaseFilter)new NullRenderer();

            try
            {
                int hr = captureGraph.SetFiltergraph(graph);
                Marshal.ThrowExceptionForHR(hr);

                AMMediaType media = new AMMediaType();
                media.majorType = MediaType.Video;
                media.subType = MediaSubType.RGB24;
                media.formatType = FormatType.VideoInfo;
                hr = grabber.SetMediaType(media);
                Marshal.ThrowExceptionForHR(hr);
                FreeMediaType(media);

                hr = graph.AddFilter(captureFilter, "WebcamSource");
                Marshal.ThrowExceptionForHR(hr);
                hr = graph.AddFilter(grabberFilter, "SampleGrabber");
                Marshal.ThrowExceptionForHR(hr);
                hr = graph.AddFilter(nullRenderer, "NullRenderer");
                Marshal.ThrowExceptionForHR(hr);

                Guid pinCategory = PinCategory.Capture;
                Guid mediaTypeVideo = MediaType.Video;
                hr = captureGraph.RenderStream(ref pinCategory, ref mediaTypeVideo, captureFilter, grabberFilter, nullRenderer);
                if (hr < 0)
                {
                    Guid previewCat = PinCategory.Preview;
                    hr = captureGraph.RenderStream(ref previewCat, ref mediaTypeVideo, captureFilter, grabberFilter, nullRenderer);
                    Marshal.ThrowExceptionForHR(hr);
                }

                AMMediaType connectedMedia = new AMMediaType();
                hr = grabber.GetConnectedMediaType(connectedMedia);
                Marshal.ThrowExceptionForHR(hr);

                VideoInfoHeader vih = (VideoInfoHeader)Marshal.PtrToStructure(connectedMedia.formatPtr, typeof(VideoInfoHeader));
                int srcWidth = vih.BmiHeader.Width;
                int srcHeight = Math.Abs(vih.BmiHeader.Height);
                bool flipVertical = vih.BmiHeader.Height > 0;
                FreeMediaType(connectedMedia);

                if (srcWidth <= 0 || srcHeight <= 0)
                {
                    throw new InvalidOperationException("Invalid webcam resolution.");
                }

                grabber.SetBufferSamples(true);
                grabber.SetOneShot(false);

                IMediaControl mediaControl = (IMediaControl)graph;
                hr = mediaControl.Run();
                Marshal.ThrowExceptionForHR(hr);

                Stream stdout = Console.OpenStandardOutput();
                ImageCodecInfo jpegCodec = GetJpegCodec();
                EncoderParameters encParams = new EncoderParameters(1);
                encParams.Param[0] = new EncoderParameter(Encoder.Quality, JpegQuality);

                byte[] rawBuffer = null;
                IntPtr unmanagedBuf = IntPtr.Zero;
                int unmanagedSize = 0;

                try
                {
                    // Allow camera auto-exposure warm-up
                    Thread.Sleep(250);

                    while (_running)
                    {
                        long t0 = Environment.TickCount;
                        int bufSize = 0;
                        hr = grabber.GetCurrentBuffer(ref bufSize, IntPtr.Zero);
                        if (hr == 0 && bufSize > 0)
                        {
                            if (bufSize > unmanagedSize)
                            {
                                if (unmanagedBuf != IntPtr.Zero) Marshal.FreeHGlobal(unmanagedBuf);
                                unmanagedBuf = Marshal.AllocHGlobal(bufSize);
                                unmanagedSize = bufSize;
                                rawBuffer = new byte[bufSize];
                            }

                            hr = grabber.GetCurrentBuffer(ref bufSize, unmanagedBuf);
                            if (hr == 0 && bufSize >= srcWidth * srcHeight * 3)
                            {
                                Marshal.Copy(unmanagedBuf, rawBuffer, 0, bufSize);
                                byte[] jpeg = EncodeRgb24ToJpeg(rawBuffer, srcWidth, srcHeight, flipVertical, jpegCodec, encParams);
                                if (jpeg != null && jpeg.Length > 0)
                                {
                                    WriteFrame(stdout, jpeg);
                                }
                            }
                        }

                        int elapsed = Environment.TickCount - (int)t0;
                        int sleep = 60 - elapsed; // ~16 FPS
                        if (sleep > 0) Thread.Sleep(sleep);
                    }
                }
                finally
                {
                    try { mediaControl.Stop(); } catch { }
                    if (unmanagedBuf != IntPtr.Zero) Marshal.FreeHGlobal(unmanagedBuf);
                }
            }
            finally
            {
                if (nullRenderer != null) Marshal.ReleaseComObject(nullRenderer);
                if (grabberFilter != null) Marshal.ReleaseComObject(grabberFilter);
                if (captureFilter != null) Marshal.ReleaseComObject(captureFilter);
                if (captureGraph != null) Marshal.ReleaseComObject(captureGraph);
                if (graph != null) Marshal.ReleaseComObject(graph);
            }
        }

        private static void WriteFrame(Stream stdout, byte[] jpeg)
        {
            int len = jpeg.Length;
            byte[] header = new byte[4];
            header[0] = (byte)((len >> 24) & 0xFF);
            header[1] = (byte)((len >> 16) & 0xFF);
            header[2] = (byte)((len >> 8) & 0xFF);
            header[3] = (byte)(len & 0xFF);
            stdout.Write(header, 0, 4);
            stdout.Write(jpeg, 0, len);
            stdout.Flush();
        }

        private static byte[] EncodeRgb24ToJpeg(byte[] rgb24, int width, int height, bool flipVertical,
                                                ImageCodecInfo codec, EncoderParameters encParams)
        {
            using (Bitmap srcBmp = new Bitmap(width, height, PixelFormat.Format24bppRgb))
            {
                BitmapData data = srcBmp.LockBits(new Rectangle(0, 0, width, height), ImageLockMode.WriteOnly, PixelFormat.Format24bppRgb);
                try
                {
                    int srcStride = width * 3;
                    int dstStride = data.Stride;
                    for (int y = 0; y < height; y++)
                    {
                        int srcRow = flipVertical ? (height - 1 - y) : y;
                        IntPtr dstPtr = IntPtr.Add(data.Scan0, y * dstStride);
                        Marshal.Copy(rgb24, srcRow * srcStride, dstPtr, srcStride);
                    }
                }
                finally
                {
                    srcBmp.UnlockBits(data);
                }

                using (Bitmap resized = new Bitmap(TargetWidth, TargetHeight, PixelFormat.Format24bppRgb))
                {
                    using (Graphics g = Graphics.FromImage(resized))
                    {
                        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.Bilinear;
                        g.DrawImage(srcBmp, 0, 0, TargetWidth, TargetHeight);
                    }
                    using (MemoryStream ms = new MemoryStream(16384))
                    {
                        if (codec != null) resized.Save(ms, codec, encParams);
                        else resized.Save(ms, ImageFormat.Jpeg);
                        return ms.ToArray();
                    }
                }
            }
        }

        private static ImageCodecInfo GetJpegCodec()
        {
            foreach (ImageCodecInfo c in ImageCodecInfo.GetImageEncoders())
            {
                if (c.FormatID == ImageFormat.Jpeg.Guid) return c;
            }
            return null;
        }

        private static IBaseFilter CreateVideoCaptureFilter(int index)
        {
            ICreateDevEnum devEnum = (ICreateDevEnum)new CreateDevEnum();
            IEnumMoniker enumMoniker = null;
            try
            {
                Guid category = FilterCategory.VideoInputDevice;
                int hr = devEnum.CreateClassEnumerator(ref category, out enumMoniker, 0);
                if (hr != 0 || enumMoniker == null) return null;

                IMoniker[] monikers = new IMoniker[1];
                int current = 0;
                while (enumMoniker.Next(1, monikers, IntPtr.Zero) == 0)
                {
                    if (current == index)
                    {
                        Guid baseFilterGuid = typeof(IBaseFilter).GUID;
                        object obj;
                        monikers[0].BindToObject(null, null, ref baseFilterGuid, out obj);
                        Marshal.ReleaseComObject(monikers[0]);
                        return (IBaseFilter)obj;
                    }
                    Marshal.ReleaseComObject(monikers[0]);
                    current++;
                }
                return null;
            }
            finally
            {
                if (enumMoniker != null) Marshal.ReleaseComObject(enumMoniker);
                Marshal.ReleaseComObject(devEnum);
            }
        }

        private static void FreeMediaType(AMMediaType mt)
        {
            if (mt.formatSize != 0 && mt.formatPtr != IntPtr.Zero)
            {
                Marshal.FreeCoTaskMem(mt.formatPtr);
                mt.formatSize = 0;
                mt.formatPtr = IntPtr.Zero;
            }
            if (mt.unkPtr != IntPtr.Zero)
            {
                Marshal.Release(mt.unkPtr);
                mt.unkPtr = IntPtr.Zero;
            }
        }
    }

    // ==================== DirectShow COM Interop Definitions ====================

    static class FilterCategory
    {
        public static readonly Guid VideoInputDevice = new Guid(0x860BB310, 0x5D01, 0x11D0, 0xBD, 0x3B, 0x00, 0xA0, 0xC9, 0x11, 0xCE, 0x86);
    }

    static class PinCategory
    {
        public static readonly Guid Capture = new Guid(0xFB6C4281, 0x0353, 0x11D1, 0x90, 0x5F, 0x00, 0x00, 0xC0, 0xCC, 0x16, 0xBA);
        public static readonly Guid Preview = new Guid(0xFB6C4282, 0x0353, 0x11D1, 0x90, 0x5F, 0x00, 0x00, 0xC0, 0xCC, 0x16, 0xBA);
    }

    static class MediaType
    {
        public static readonly Guid Video = new Guid(0x73646976, 0x0000, 0x0010, 0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71);
    }

    static class MediaSubType
    {
        public static readonly Guid RGB24 = new Guid(0xE436EB7D, 0x524F, 0x11CE, 0x9F, 0x53, 0x00, 0x20, 0xAF, 0x0B, 0xA7, 0x70);
    }

    static class FormatType
    {
        public static readonly Guid VideoInfo = new Guid(0x05589F80, 0xC356, 0x11CE, 0xBF, 0x01, 0x00, 0xAA, 0x00, 0x55, 0x59, 0x5A);
    }

    [ComImport, Guid("E436EBB3-524F-11CE-9F53-0020AF0BA770")]
    class FilterGraph { }

    [ComImport, Guid("BF87B6E1-8C27-11D0-B3F0-00AA003761C5")]
    class CaptureGraphBuilder2 { }

    [ComImport, Guid("C1F400A0-3F08-11D3-9F0B-006008039E37")]
    class SampleGrabber { }

    [ComImport, Guid("C1F400A4-3F08-11D3-9F0B-006008039E37")]
    class NullRenderer { }

    [ComImport, Guid("62BE5D10-60EB-11D0-BD3B-00A0C911CE86")]
    class CreateDevEnum { }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("29840822-5B84-11D0-BD3B-00A0C911CE86")]
    interface ICreateDevEnum
    {
        [PreserveSig]
        int CreateClassEnumerator([In] ref Guid pType, [Out] out IEnumMoniker ppEnumMoniker, [In] int dwFlags);
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("56A86895-0AD4-11CE-B03A-0020AF0BA770")]
    interface IBaseFilter { }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("56A868A9-0AD4-11CE-B03A-0020AF0BA770")]
    interface IGraphBuilder
    {
        [PreserveSig] int AddFilter([In] IBaseFilter pFilter, [In, MarshalAs(UnmanagedType.LPWStr)] string pName);
        [PreserveSig] int RemoveFilter([In] IBaseFilter pFilter);
        [PreserveSig] int EnumFilters([Out] out IntPtr ppEnum);
        [PreserveSig] int FindFilterByName([In, MarshalAs(UnmanagedType.LPWStr)] string pName, [Out] out IBaseFilter ppFilter);
        [PreserveSig] int ConnectDirect([In] IntPtr ppinOut, [In] IntPtr ppinIn, [In] IntPtr pmt);
        [PreserveSig] int Reconnect([In] IntPtr ppin);
        [PreserveSig] int Disconnect([In] IntPtr ppin);
        [PreserveSig] int SetDefaultSyncSource();
        [PreserveSig] int Connect([In] IntPtr ppinOut, [In] IntPtr ppinIn);
        [PreserveSig] int Render([In] IntPtr ppinOut);
        [PreserveSig] int RenderFile([In, MarshalAs(UnmanagedType.LPWStr)] string lpcwstrFile, [In, MarshalAs(UnmanagedType.LPWStr)] string lpcwstrPlayList);
        [PreserveSig] int AddSourceFilter([In, MarshalAs(UnmanagedType.LPWStr)] string lpcwstrFileName, [In, MarshalAs(UnmanagedType.LPWStr)] string lpcwstrFilterName, [Out] out IBaseFilter ppFilter);
        [PreserveSig] int SetLogFile([In] IntPtr hFile);
        [PreserveSig] int Abort();
        [PreserveSig] int ShouldOperationContinue();
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("93E5A4E0-2D50-11D2-ABFA-00A0C9C6E38D")]
    interface ICaptureGraphBuilder2
    {
        [PreserveSig] int SetFiltergraph([In] IGraphBuilder pfg);
        [PreserveSig] int GetFiltergraph([Out] out IGraphBuilder ppfg);
        [PreserveSig] int SetOutputFileName([In] ref Guid pType, [In, MarshalAs(UnmanagedType.LPWStr)] string lpstrFile, [Out] out IBaseFilter ppbf, [Out] out IntPtr ppSink);
        [PreserveSig] int FindInterface([In] IntPtr pCategory, [In] IntPtr pType, [In] IBaseFilter pbf, [In] ref Guid riid, [Out, MarshalAs(UnmanagedType.IUnknown)] out object ppint);
        [PreserveSig] int RenderStream([In] ref Guid PinCategory, [In] ref Guid MediaType, [In, MarshalAs(UnmanagedType.IUnknown)] object pSource, [In] IBaseFilter pfCompressor, [In] IBaseFilter pfRenderer);
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("6B652FFF-11FE-4FCE-92AD-0266B5D7C78F")]
    interface ISampleGrabber
    {
        [PreserveSig] int SetOneShot([In, MarshalAs(UnmanagedType.Bool)] bool OneShot);
        [PreserveSig] int SetMediaType([In, MarshalAs(UnmanagedType.LPStruct)] AMMediaType pmt);
        [PreserveSig] int GetConnectedMediaType([Out, MarshalAs(UnmanagedType.LPStruct)] AMMediaType pmt);
        [PreserveSig] int SetBufferSamples([In, MarshalAs(UnmanagedType.Bool)] bool BufferThem);
        [PreserveSig] int GetCurrentBuffer([In, Out] ref int pBufferSize, [In] IntPtr pBuffer);
        [PreserveSig] int GetCurrentSample([Out] out IntPtr ppSample);
        [PreserveSig] int SetCallback([In] IntPtr pCallback, [In] int WhichMethodToCallback);
    }

    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsDual), Guid("56A868B1-0AD4-11CE-B03A-0020AF0BA770")]
    interface IMediaControl
    {
        [PreserveSig] int Run();
        [PreserveSig] int Pause();
        [PreserveSig] int Stop();
    }

    [StructLayout(LayoutKind.Sequential)]
    class AMMediaType
    {
        public Guid majorType;
        public Guid subType;
        [MarshalAs(UnmanagedType.Bool)] public bool fixedSizeSamples;
        [MarshalAs(UnmanagedType.Bool)] public bool temporalCompression;
        public int sampleSize;
        public Guid formatType;
        public IntPtr unkPtr;
        public int formatSize;
        public IntPtr formatPtr;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct RECT { public int Left, Top, Right, Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    struct BitmapInfoHeader
    {
        public int Size;
        public int Width;
        public int Height;
        public short Planes;
        public short BitCount;
        public int Compression;
        public int ImageSize;
        public int XPelsPerMeter;
        public int YPelsPerMeter;
        public int ClrUsed;
        public int ClrImportant;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct VideoInfoHeader
    {
        public RECT SrcRect;
        public RECT TargetRect;
        public int BitRate;
        public int BitErrorRate;
        public long AvgTimePerFrame;
        public BitmapInfoHeader BmiHeader;
    }
}

