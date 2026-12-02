# Payment Service

Payment Service quản lý credit, quyền lợi gói FREE/PRO/PREMIUM, đơn hàng và thanh toán qua PayOS (mua một lần) hoặc thẻ qua Stripe sandbox (gói tự gia hạn, xem [Thanh toán thẻ](#thanh-toán-thẻ-stripe-sandbox)). Service dùng Java 21, Spring Boot 3.5, MongoDB replica set và RabbitMQ; port `8087`, context path `/payment`.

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
| POST | `/webhooks/stripe` | Public route, `Stripe-Signature` | Webhook kênh thẻ; 503 khi kênh tắt, 400 khi chữ ký sai |
| GET | `/api/v1/subscriptions/current` | JWT | Gói và kỳ hiện tại |
| GET | `/api/v1/subscriptions/current/plan-limits` | JWT | Effective entitlement cho user hiện tại |
| POST | `/api/v1/subscriptions/subscribe` | JWT, header `Idempotency-Key` | Đăng ký gói bằng thẻ (Stripe): tạo order và trả URL trang thanh toán; PayOS dùng `/payment-orders` |
| PUT | `/api/v1/subscriptions/change` | JWT, header `Idempotency-Key` | Nâng cấp gói cho subscription thẻ; trả `orderId` và trạng thái, quyền lợi đổi sau webhook |
| POST | `/api/v1/subscriptions/cancel` | JWT | Hủy gia hạn vào cuối kỳ (subscription thẻ), giữ quyền lợi tới hết kỳ |
| POST | `/api/v1/subscriptions/resume` | JWT | Bật lại gia hạn trước khi kỳ kết thúc |
| POST | `/api/v1/subscriptions/billing-portal` | JWT | URL trang quản lý thẻ và hóa đơn của chính user |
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
| POST | `/api/v1/internal/credits/refund` | Internal API key | Hoàn credit của một giao dịch USAGE (xem bên dưới) |
| GET | `/api/v1/internal/subscriptions/plan-limits-for-user` | Internal API key | Effective entitlement theo `userId` |

Gateway chặn toàn bộ `/api/v1/internal/**` từ client ngoài. Internal service request phải gửi `X-Internal-Api-Key`; user API dùng JWT và lấy user identity từ JWT subject. Các order, history và balance đều kiểm tra owner.

### Hoàn credit nội bộ

`POST /api/v1/internal/credits/refund` trả credit của một lần `consume` về đúng các grant đã bị trừ. Chỉ service nội bộ gọi được (`X-Internal-Api-Key`, JWT người dùng không thay thế).

Request:

```json
{ "userId": "…", "originalReferenceId": "<referenceId của consume>", "refundReferenceId": "<khóa idempotency của lần hoàn>", "reason": "tùy chọn, tối đa 300 ký tự" }
```

Response (`ApiResponse.data`): `{ "newBalance": 0, "transactionId": "…", "refundedAmount": 0 }`.

- **Idempotent:** gửi lại cùng `refundReferenceId` và cùng `userId` + `originalReferenceId` trả lại kết quả cũ, không cộng thêm. Cùng `refundReferenceId` nhưng giao dịch gốc khác trả 409 `IDEMPOTENCY_KEY_CONFLICT`.
- **Một giao dịch gốc chỉ được hoàn một lần:** hoàn lần hai bằng `refundReferenceId` khác trả 409 `DUPLICATE_TRANSACTION`.
- **Không tìm thấy, không phải USAGE hoặc thuộc user khác:** 404 `CREDIT_TRANSACTION_NOT_FOUND` (7004), không tiết lộ giao dịch của user khác.
- **`refundedAmount` có thể nhỏ hơn số đã trừ:** phần thuộc grant đã hết hạn hoặc bị thu hồi không được cộng lại; một grant không bao giờ vượt `originalAmount`. Nếu không còn grant nào hoàn được, vẫn ghi giao dịch REFUND với `refundedAmount = 0` để giữ idempotency.
- Mỗi lần hoàn ghi một giao dịch `REFUND` (liên kết giao dịch gốc, có allocation theo từng grant), giảm `creditUsed` của kỳ entitlement còn ACTIVE và ghi outbox `credit.refunded`.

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

## Thanh toán thẻ (Stripe sandbox)

Gói trả phí có thể đăng ký bằng thẻ và tự gia hạn mỗi kỳ qua Stripe. Kênh này **chỉ chạy với key sandbox** (`sk_test_`/`rk_test_`): service từ chối key live, thiếu key hoặc thiếu webhook secret và tự tắt kênh (log chỉ ghi lý do, không in giá trị). Mặc định **tắt**; khi tắt, mọi luồng PayOS không đổi. Mua Credit vẫn chỉ qua PayOS. Mỗi tài khoản chỉ có một kênh quản lý gói tại một thời điểm: đang có kỳ PayOS thì chưa mở được subscription thẻ, và ngược lại.

### Biến môi trường

| Biến | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `STRIPE_ENABLED` | `false` | Bật kênh thẻ |
| `STRIPE_SECRET_KEY` | trống | Secret key sandbox `sk_test_...` |
| `STRIPE_WEBHOOK_SECRET` | trống | `whsec_...` do `stripe listen` in ra hoặc của endpoint trong Dashboard sandbox |
| `STRIPE_SUCCESS_URL` / `STRIPE_CANCEL_URL` | `http://localhost:5173/billing/success` / `/billing/cancel` | Trang frontend sau khi đóng trang thanh toán; backend thêm `orderCode`, `orderId`, `provider=stripe` |
| `STRIPE_PORTAL_RETURN_URL` | `http://localhost:5173/billing` | Nơi quay về từ trang quản lý thẻ |
| `STRIPE_ATTACH_TEST_CLOCK` | `false` | Gắn Test Clock cho customer **mới** để demo gia hạn |

Mẫu tên biến: [.env.example](.env.example). Lưu ý: file `payment-service/.env` hiện **đang bị Git theo dõi** (dù có trong `.gitignore`), nên **không ghi key vào đó**. Khi chạy Docker, đặt giá trị trong `.env.local-runtime` ở repo tổng (đã bị Git ignore) và dùng `docker-compose.stripe.yml` để chuyển vào container; khi chạy `./mvnw.cmd spring-boot:run`, đặt biến trong shell.

### Thiết lập một lần

1. Cài Stripe CLI (Scoop: `scoop bucket add stripe https://github.com/stripe/scoop-stripe-cli.git` rồi `scoop install stripe`; hoặc tải zip ở trang releases của Stripe CLI) và chạy `stripe login`. Khi Stripe hỏi tài khoản, chọn **sandbox** (ví dụ "environnement de test ...") — không chọn Live account.
2. Dashboard sandbox → Developers → API keys → chép Secret key `sk_test_...`. Thanh trên cùng của Dashboard phải ghi môi trường test.
3. Mở một terminal riêng và để chạy, chuyển webhook về Gateway:
   ```powershell
   stripe listen --events checkout.session.completed,invoice.paid,invoice.payment_failed,customer.subscription.updated,customer.subscription.deleted,customer.subscription.pending_update_expired --forward-to localhost:8090/payment/webhooks/stripe
   ```
   Bản Stripe CLI hiện tại **bắt buộc** có `--events` (hoặc `--all-snapshot`); thiếu thì lệnh báo lỗi "must specify events to forward" và thoát. Lệnh in ra `whsec_...` (lấy lại bất cứ lúc nào bằng `stripe listen --print-secret`). Nếu thay vào đó đăng ký endpoint trong Dashboard, chọn đúng sáu event ở trên.
4. Thêm vào `.env.local-runtime`: `STRIPE_ENABLED=true`, `STRIPE_SECRET_KEY=...`, `STRIPE_WEBHOOK_SECRET=...` (và `STRIPE_ATTACH_TEST_CLOCK=true` nếu cần demo gia hạn).
5. Build lại và khởi động lại **api-gateway** (đã thêm `/payment/webhooks/stripe` vào danh sách route công khai; thiếu bước này Gateway trả 401 cho webhook Stripe) và payment-service với override:
   ```powershell
   docker compose --env-file .env.local-runtime -f docker-compose.yml -f docker-compose.local.yml -f docker-compose.stripe.yml up -d --no-deps --build api-gateway payment-service
   ```
   Nếu stack local của bạn đang chạy với `docker-compose.internal-key.yml` (khóa nội bộ `INTERNAL_API_KEY` cho Gateway và payment-service), thêm `-f docker-compose.internal-key.yml` vào lệnh trên, nếu không container mới sẽ mất khóa này và Gateway từ chối request đã đăng nhập.
6. Kiểm tra: log khởi động có dòng `Stripe card channel is enabled (sandbox key)` và `GET /payment/api/v1/subscriptions/plans` trả `paymentChannels` có `STRIPE` cho gói PRO/PREMIUM. Nếu kênh không bật, log nêu lý do (`MISSING_CONFIG` hoặc key live bị từ chối) và `paymentChannels` chỉ có `PAYOS`.

Các gói có giá trong catalog phải đang `active` (xem `PAYMENT_PRO_ACTIVE` và catalog admin). Giá VND là zero-decimal trong Stripe nên `unit_amount` bằng đúng số đồng.

Nếu admin đổi giá khi một checkout Stripe cùng gói vẫn đang chờ, lần đăng ký tiếp theo sẽ hết hạn checkout cũ và tạo order mới theo giá catalog hiện hành. Order đã tạo vẫn giữ nguyên snapshot giá lúc tạo.

### Hết lần thử lại thì hủy subscription

Để tài khoản về FREE đúng cách khi thẻ liên tục bị từ chối, trong Dashboard sandbox vào Settings → Billing → Subscriptions and emails → mục quản lý thanh toán thất bại của subscription (Manage failed payments) và chọn khi hết lần thử lại là **Cancel the subscription**. Tên menu có thể đổi theo phiên bản Dashboard. Khi Stripe hủy subscription, service nhận `customer.subscription.deleted`; đến hết `currentPeriodEnd` job hết hạn đưa tài khoản về FREE.

### Thẻ test

Hạn dùng: ngày bất kỳ trong tương lai; CVC: 3 số bất kỳ.

| Số thẻ | Kết quả |
| --- | --- |
| `4242 4242 4242 4242` | Thanh toán thành công |
| `4000 0000 0000 0002` | Bị từ chối |
| `4000 0000 0000 9995` | Không đủ tiền |
| `4000 0000 0000 0341` | Gắn thẻ được nhưng **thu tiền thất bại** — dùng cho gia hạn thất bại và nâng cấp thất bại |
| `4000 0025 0000 3155` | Cần xác thực 3D Secure. Nâng cấp bằng thẻ chưa hỗ trợ xác thực, nên coi như thất bại |

### Kịch bản demo

1. **Đăng ký:** Billing → "Pay by card" → thẻ `4242...` → quay về trang kết quả. Quyền lợi chỉ có sau webhook `invoice.paid`; trang kết quả đọc trạng thái từ backend.
2. **Gia hạn bằng Test Clock:** đặt `STRIPE_ATTACH_TEST_CLOCK=true` **trước khi** một user mới đăng ký lần đầu (clock chỉ gắn lúc tạo customer; user đã có customer thì không gắn được). Sau khi đăng ký, vào Dashboard sandbox → Billing → Test clocks → chọn clock `memap-<userId>` → Advance time tới sau ngày kết thúc kỳ. Stripe tạo hóa đơn gia hạn, webhook `invoice.paid` mở kỳ mới. Bằng CLI: `stripe test_helpers test_clocks advance <clock_id> --frozen-time <unix_time>`.
3. **Gia hạn thất bại:** trước khi tua, Billing → "Manage card" → thêm thẻ `4000 0000 0000 0341` làm mặc định. Tua qua ngày gia hạn: subscription chuyển `PAST_DUE`, Billing hiện banner "Update card". Tua tiếp qua các lần thử lại; hết lần thử thì Stripe hủy subscription và sau `currentPeriodEnd` tài khoản về FREE. Nếu hóa đơn được thu ở một lần thử lại (hoặc thanh toán qua trang quản lý thẻ) thì kỳ mới được cấp đúng một lần.
4. **Hủy và bật lại:** Billing → "Cancel renewal" (xác nhận) → gói vẫn dùng tới hết kỳ; "Resume renewal" để bật lại trước khi kỳ kết thúc.
5. **Nâng cấp:** với subscription thẻ đang `ACTIVE` và chưa đặt hủy, Billing → "Review upgrade deductions" → "Pay with saved card". Stripe chỉ thu số tiền còn lại sau khấu trừ; thẻ `4000 0000 0000 0341` làm nâng cấp thất bại, gói và kỳ cũ được giữ nguyên.
6. **Tắt kênh:** `STRIPE_ENABLED=false` rồi khởi động lại: Billing chỉ còn PayOS, `/webhooks/stripe` trả 503.

### Giới hạn

**Giá gói phải đủ lớn để Stripe thu tiền.** Hóa đơn dưới mức thu tối thiểu của Stripe không bị thu (`amount_paid=0`, Stripe ghi khoản đó vào số dư khách) nên không khớp số tiền của order, và hệ thống đưa order sang `REVIEW_REQUIRED` thay vì cấp quyền lợi. Hiện tượng này gặp khi E2E với giá PRO cấu hình 2.000đ (`PAYMENT_PRO_AMOUNT_VND`); E2E dùng 99.000đ. Hãy kiểm tra giá catalog trước khi bật kênh thẻ. Backend chưa chặn đăng ký khi giá thấp hơn mức tối thiểu vì chưa có ngưỡng được chủ dự án xác nhận.

Chỉ sandbox (không thu tiền thật, không hoàn tiền tự động, không thuế/VAT, không đổi gói giữa hai kênh). Kỳ của subscription thẻ lấy theo kỳ hóa đơn của Stripe (UTC). Đang `PAST_DUE` hoặc đã đặt hủy thì không nâng cấp được cho đến khi sửa thẻ hoặc bật lại gia hạn.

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
- PayOS không có gia hạn/thu tiền tự động; khi kỳ kết thúc người dùng được nhắc mua kỳ mới. Gói trả bằng thẻ (Stripe sandbox) tự gia hạn, xem mục Thanh toán thẻ.
