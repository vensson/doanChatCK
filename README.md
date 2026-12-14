# doanChatCK

Ứng dụng **Chat Nội Bộ P2P Lai (Hybrid P2P LAN Chat)** thuần Java SE (Java Ant, không phụ thuộc thư viện ngoài), theo mô hình MVC.

## Tính năng chính
- **Xác thực tài khoản**: Đăng ký/Đăng nhập với User ID độc nhất `@username`, tên hiển thị Unicode tiếng Việt, mật khẩu băm SHA-256 (`data/accounts.dat`).
- **Kết bạn & Giới hạn tin nhắn**: Gửi/Chấp nhận/Từ chối lời mời kết bạn; tối đa 3 tin nhắn làm quen khi chưa là bạn bè.
- **Chat P2P TCP**: Nhắn tin 1-1 trực tiếp, Chat nhóm P2P Mesh, Gửi File P2P qua luồng TCP riêng (có Progress Bar, Cancel & Resume).
- **Gọi Thoại & Video P2P UDP**: Âm thanh PCM 16kHz (Java Sound API) và Video 18 FPS nén JPEG phân mảnh qua UDP (màn hình lớn đối phương + PiP bản thân).
- **NLP Quick Reply**: Gợi ý 3 câu trả lời nhanh tiếng Việt bằng TF-IDF + từ điển `data/nlp_dictionary.txt`.
- **Chặn người dùng**: Chặn/Bỏ chặn người dùng ở cả Central Server và tầng P2P Socket Listener.

## Cách chạy
1. Chạy `doanchat.ServerMain` trước để mở Central Registry Server (Port `9000`).
2. Chạy `doanchat.Doanchat` để mở các cửa sổ Client và kết nối tới IP LAN của Server.

