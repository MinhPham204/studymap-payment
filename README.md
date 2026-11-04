# Payment Service

Payment Service quản lý credit, quyền lợi gói FREE/PRO, đơn hàng và thanh toán qua PayOS. Service dùng Java 21, Spring Boot 3.5, MongoDB replica set và RabbitMQ; port `8087`, context path `/payment`.

## Luồng thanh toán

1. Client yêu cầu tạo order bằng `orderType` và `productCode`; backend đọc giá/quyền lợi từ catalog cấu hình, chụp snapshot vào order và tạo PayOS payment link.
2. Người dùng thanh toán trên trang PayOS hosted. Return URL chỉ đưa người dùng về trang kết quả; query string từ trình duyệt không xác nhận đã thanh toán.
3. `POST /webhooks/payos` xác minh signature, tìm order bằng `orderCode`, đối chiếu amount và ghi callback audit.
4. Trong Mongo transaction, backend ghi payment, đánh dấu order và cấp quyền lợi tối đa một lần. Callback sai thứ tự hoặc dữ liệu không khớp được giữ ở trạng thái cần đối soát.
5. Reconciliation job kiểm tra order đang chờ bằng API PayOS; outbox retry gửi event sau khi transaction được commit.

PayOS được cấu hình ở **môi trường live**. Không dùng sandbox/test key. Không thực hiện pay-out hoặc hoàn tiền tự động; hoàn tiền nếu cần được xử lý thủ công ngoài phạm vi luồng này. Không có Enterprise trong catalog hiện hành và không có UI quản trị giá/gói trong change này.

## Quyền lợi và credit

- FREE nhận 50 credit theo tháng lịch `Asia/Ho_Chi_Minh`; credit hết hạn cuối kỳ và không cộng dồn.
- Mỗi kỳ PRO đã thanh toán cấp credit của kỳ đó; credit PRO hết hạn khi kỳ kết thúc, không cộng dồn.
- Credit mua thêm không hết hạn và được giữ khi đổi gói.
- Chỉ cấp FREE hoặc PRO theo quyền lợi hiện hành; debit ưu tiên grant của gói hiện tại rồi đến grant PURCHASE. Một tác vụ có thể trừ nhiều grant.
- Balance API trả tổng số dư cùng breakdown theo nguồn. Các tác vụ AI bị giới hạn bởi credit còn khả dụng.
- Khi PRO hết hạn, quyền lợi chuyển về FREE; dữ liệu vượt hạn mức được xem/xóa nhưng không được tạo thêm hoặc tăng usage. Credit PURCHASE còn nguyên.

Giá PRO lấy từ `PAYMENT_PRO_AMOUNT_VND`; bật/tắt checkout bằng `PAYMENT_PRO_ACTIVE`. Các credit package được khai báo trong `payment.plans.credit-packages` ở cấu hình backend. Giá hiển thị bằng VND. Catalog mặc định hiện chưa bật PRO và danh sách credit package rỗng; cần cấu hình catalog hợp lệ trước khi mở checkout live. Không tự đặt giá trong frontend.

## API

Base URL trực tiếp `http://localhost:8087/payment`; qua Gateway `http://localhost:8090/payment`. Tất cả path bên dưới nằm dưới base URL.

| Method | Path | Quyền truy cập | Mục đích |
| --- | --- | --- | --- |
| GET | `/api/v1/subscriptions/plans` | Public | Catalog FREE/PRO công khai, VND |
| GET | `/api/v1/credits/packages` | Public | Credit package đang active/visible |
| POST | `/webhooks/payos` | Public route, PayOS signature | Webhook thanh toán; không nhận JWT |
| GET | `/api/v1/subscriptions/current` | JWT | Gói và kỳ hiện tại |
| GET | `/api/v1/subscriptions/current/plan-limits` | JWT | Effective entitlement cho user hiện tại |
| POST | `/api/v1/subscriptions/subscribe` | JWT | Tạo order PRO và trả checkout URL |
| PUT | `/api/v1/subscriptions/change` | JWT | Tạo order cho thay đổi gói được hỗ trợ |
| POST | `/api/v1/subscriptions/cancel` | JWT | Từ chối gia hạn ở kỳ tiếp theo |
| GET | `/api/v1/subscriptions/reminder` | JWT | Trạng thái panel nhắc gia hạn |
| POST | `/api/v1/subscriptions/reminder/snooze` | JWT | Hoãn nhắc theo state server |
| POST | `/api/v1/subscriptions/reminder/decline` | JWT | Từ chối gia hạn kỳ tiếp theo |
| POST | `/api/v1/payment-orders` | JWT | Tạo order PRO period hoặc credit top-up |
| GET | `/api/v1/payment-orders/{orderId}` | JWT, owner-only | Tra cứu order |
| GET | `/api/v1/payment-orders/by-order-code/{orderCode}` | JWT, owner-only | Tra cứu trạng thái sau PayOS redirect |
| POST | `/api/v1/payment-orders/{orderId}/cancel` | JWT, owner-only | Hủy order chưa thanh toán |
| GET | `/api/v1/payments/history` | JWT | Lịch sử payment dạng DTO, owner-only |
| GET | `/api/v1/credits/balance` | JWT | Tổng balance và breakdown nguồn |
| GET | `/api/v1/credits/history` | JWT | Ledger/allocations theo user |
| POST | `/api/v1/internal/credits/consume` | Internal API key | Service-to-service consume credit |
| GET | `/api/v1/internal/subscriptions/plan-limits-for-user` | Internal API key | Effective entitlement theo `userId` |

Gateway chặn toàn bộ `/api/v1/internal/**` từ client ngoài. Internal service request phải gửi `X-Internal-Api-Key`; user API dùng JWT và lấy user identity từ JWT subject. Các order, history và balance đều kiểm tra owner.

Tạo order chỉ nhận loại sản phẩm và code; amount/credit/period được lấy từ backend catalog, không tin giá do client gửi. Client cần gửi `Idempotency-Key` để retry cùng yêu cầu không tạo order khác.

## Cấu hình

Spring Boot nạp tùy chọn `.env` tại working directory. Sao chép `.env.example` và điền credential PayOS live từ secret manager. Không commit key thật hoặc in key vào log.

Các cấu hình trọng yếu:

| Biến | Ý nghĩa |
| --- | --- |
| `PAYOS_CLIENT_ID` | PayOS client ID live |
| `PAYOS_API_KEY` | PayOS API key live |
| `PAYOS_CHECKSUM_KEY` | Key xác minh signature live |
| `PAYOS_RETURN_URL` / `PAYOS_CANCEL_URL` | URL frontend sau khi đóng trang thanh toán |
| `INTERNAL_API_KEY` | Shared key cho service-to-service |
| `PAYMENT_PRO_AMOUNT_VND` | Giá PRO bằng VND (placeholder trong `application.yml`) |
| `PAYMENT_PRO_ACTIVE` | Bật/tắt checkout PRO |
| `MONGO_URI` | MongoDB replica set; transaction cần replica set |
| `PAYMENT_RECONCILIATION_ENABLED` | Bật đối soát order đang chờ |

Catalog và danh sách package được cấu hình backend-side; không có endpoint admin để sửa catalog trong change này. Hãy xác minh `PAYMENT_PRO_ACTIVE`, amount, package và callback URL trước khi bật go-live. Không chạy script tạo index trên database đang dùng thật nếu chưa xác nhận target; `database.js` mặc định chỉ mô tả, `INITIALIZE_DATABASE = false`.

## Chạy và kiểm tra

Từ thư mục service, cần Java 21 và MongoDB replica set, Redis, RabbitMQ, Keycloak:

```powershell
./mvnw.cmd spring-boot:run
./mvnw.cmd -DskipTests package
```

Health: `/payment/actuator/health`; OpenAPI JSON: `/payment/api-docs`; Swagger UI: `/payment/swagger-ui.html`.

Kiểm tra unit theo nhóm bằng Maven `-Dtest=...`. Một số integration/context test dùng Testcontainers và cần Docker. Không xác nhận thanh toán thật bằng cách mở return URL; chỉ webhook đã xác minh hoặc reconciliation từ backend mới có thể ghi nhận thanh toán.

## Persistence và event

Các collection do luồng hiện tại dùng gồm `tbl_payment_orders`, `tbl_payments`, `tbl_processed_payment_callbacks`, `tbl_payment_order_counters`, `tbl_credit_grants`, `tbl_credit_transaction_allocations`, `tbl_credit_transactions`, `tbl_credit_accounts`, `tbl_payment_outbox`, `tbl_subscriptions`, và `tbl_renewal_reminders`. Xem [database.js](src/main/resources/db/mongo/database.js) để biết fields/index dự kiến. Index phải được tạo/đối chiếu theo quy trình triển khai; không tự động xóa collection Stripe cũ.

Events được ghi vào transactional outbox cùng cập nhật payment/entitlement rồi dispatcher gửi tới RabbitMQ `payment.events`. Các consumer xử lý sự kiện subscription expiration cần idempotent theo `eventId`.

## Giới hạn hiện tại

- Refund được thao tác thủ công; API hoàn tiền chưa triển khai.
- Pay-out không thuộc luồng này.
- Không có Stripe compatibility hoặc di chuyển dữ liệu Stripe production; môi trường dev hiện không có payment cũ cần migrate.
- Không có Enterprise và admin catalog UI/API.
- Không có gia hạn/thu tiền tự động; khi kỳ kết thúc người dùng được nhắc mua kỳ mới.
