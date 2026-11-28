# Bộ dữ liệu huấn luyện sentiment

`training.tsv` được chuyển đổi từ split Train và Dev của UIT-ViSFD, bộ dữ liệu tiếng Việt do nhóm nghiên cứu UIT, ĐHQG TP.HCM công bố. Sau khi bỏ comment rỗng và các comment có số nhãn đồng hạng, file có 7.466 mẫu: 4.288 tích cực, 2.870 tiêu cực và 308 trung tính.

`validation.tsv` chứa riêng 936 mẫu của split Dev. Khi huấn luyện, nhãn trung tính được gán trọng số 4 lần vì tập gốc ít mẫu trung tính; trọng số này được chọn bằng Dev trước khi gộp Dev vào training.

`evaluation.tsv` giữ riêng split Test, có 1.861 mẫu: 1.033 tích cực, 756 tiêu cực và 72 trung tính. Bộ này chỉ dùng để tính accuracy, macro-F1 và F1 từng nhãn; không dùng để huấn luyện mô hình.

Mỗi comment có nhãn tổng thể bằng cách lấy đa số từ các nhãn polarity theo khía cạnh trong dữ liệu gốc. Mô hình vì vậy học nhiều từ về tính năng, pin, camera, giá và phụ kiện hơn bộ lọc 3.501 mẫu trước đây. Dữ liệu gốc vẫn là review smartphone, chưa phải review thuê máy ảnh thực tế; kết quả benchmark không đảm bảo chính xác tương tự với mọi câu của LensRent.

## Tái tạo TSV từ nguồn

Tải `UIT-ViSFD.zip` từ [repository của tác giả](https://github.com/LuongPhan/UIT-ViSFD), sau đó chạy từ thư mục gốc project trong PowerShell:

```powershell
.\scripts\prepare-sentiment-dataset.ps1 -ArchivePath .\UIT-ViSFD.zip
```

Script ghép Train + Dev làm training, lưu riêng Dev để tái kiểm tra trọng số, giữ nguyên Test làm evaluation, ánh xạ polarity theo đa số và bỏ mẫu hòa. Các TSV đã được commit để nhóm không cần tải hoặc chạy script khi khởi động app.

UIT-ViSFD gồm 11.122 comment được gán nhãn thủ công và được công bố cho mục đích nghiên cứu. Nếu dùng cho mục đích thương mại, cần liên hệ tác giả. Nguồn: [UIT-ViSFD](https://github.com/LuongPhan/UIT-ViSFD). Hãy trích dẫn:

Phan et al. (2021), “SA2SL: From Aspect-Based Sentiment Analysis to Social Listening System for Business Intelligence,” Knowledge Science, Engineering and Management, Springer. https://doi.org/10.1007/978-3-030-82147-0_53
