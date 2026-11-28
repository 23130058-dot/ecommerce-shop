package com.example.ecommerceshop.shopping;

import com.example.ecommerceshop.shopping.ShoppingDtos.RentalPaymentStatus;
import com.example.ecommerceshop.wallet.ZaloPayWalletTopUpDtos.RedirectConfirmation;
import com.example.ecommerceshop.wallet.ZaloPayWalletTopUpDtos.CallbackRequest;
import com.example.ecommerceshop.wallet.ZaloPayWalletTopUpDtos.CallbackResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ZaloPayRentalPaymentService {
    private static final DateTimeFormatter APP_TRANS_DATE = DateTimeFormatter.ofPattern("yyMMdd");
    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final boolean enabled;
    private final String appId;
    private final String key1;
    private final String key2;
    private final String createOrderEndpoint;
    private final String queryOrderEndpoint;
    private final String redirectUrl;

    public ZaloPayRentalPaymentService(JdbcTemplate jdbc, JsonMapper jsonMapper,
                                       @Value("${app.wallet.zalopay.enabled:true}") boolean enabled,
                                       @Value("${app.wallet.zalopay.app-id:554}") String appId,
                                       @Value("${app.wallet.zalopay.key1:}") String key1,
                                       @Value("${app.wallet.zalopay.key2:}") String key2,
                                       @Value("${app.wallet.zalopay.create-order-endpoint:https://sandbox.zalopay.com.vn/v001/tpe/createorder}") String createOrderEndpoint,
                                       @Value("${app.wallet.zalopay.query-order-endpoint:https://sandbox.zalopay.com.vn/v001/tpe/getstatusbyapptransid}") String queryOrderEndpoint,
                                       @Value("${app.wallet.zalopay.rental-redirect-url:http://localhost:5173/checkout/zalopay-result}") String redirectUrl) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.enabled = enabled;
        this.appId = appId;
        this.key1 = key1;
        this.key2 = key2;
        this.createOrderEndpoint = createOrderEndpoint;
        this.queryOrderEndpoint = queryOrderEndpoint;
        this.redirectUrl = redirectUrl;
    }

    @Transactional
    public StartResult start(long userId, long rentalId, BigDecimal amount) {
        requireConfigured();
        long amountVnd = wholeVnd(amount);
        String appTransId = APP_TRANS_DATE.format(LocalDateTime.now(VIETNAM_ZONE)) + "_R" + rentalId + "_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.update("""
                INSERT INTO rental_payment_requests(rental_id,user_id,order_id,amount,status,expires_at)
                VALUES(?,?,?,?,'PENDING',CURRENT_TIMESTAMP+INTERVAL '15 minutes')
                """, rentalId, userId, appTransId, amountVnd);

        try {
            Map<String, String> payload = createOrderPayload(userId, rentalId, amountVnd, appTransId);
            HttpRequest request = HttpRequest.newBuilder().uri(URI.create(createOrderEndpoint)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(formEncode(payload), StandardCharsets.UTF_8)).build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode body = jsonMapper.readTree(response.body());
            String payUrl = body.path("orderurl").asText("");
            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || body.path("returncode").asInt(-1) != 1 || !isTrustedPaymentUrl(payUrl)) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "ZaloPay chưa tạo được giao dịch thanh toán. Vui lòng thử lại hoặc chọn ví LensRent.");
            }
            jdbc.update("UPDATE rental_payment_requests SET pay_url=?,updated_at=CURRENT_TIMESTAMP WHERE order_id=?",
                    payUrl, appTransId);
            return new StartResult(appTransId, payUrl);
        } catch (ResponseStatusException failure) {
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Không kết nối được ZaloPay Sandbox.");
        } catch (Exception failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Không thể khởi tạo giao dịch ZaloPay. Vui lòng thử lại sau.");
        }
    }

    @Transactional
    public RentalPaymentStatus confirmRedirect(long userId, RedirectConfirmation redirect) {
        requireConfigured();
        if (!validRedirect(redirect)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thông tin trả về từ ZaloPay không hợp lệ.");
        }
        PaymentOrder order = findOrder(userId, redirect.appTransId(), true);
        if (order == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch thanh toán đơn thuê.");
        verifyMerchantOrder(order, redirect.appId(), redirect.amount());
        if ("PENDING".equals(order.status())) refreshFromProvider(order);
        return readStatus(userId, redirect.appTransId());
    }

    @Transactional
    public RentalPaymentStatus status(long userId, String orderId) {
        PaymentOrder order = findOrder(userId, orderId, true);
        if (order == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch thanh toán đơn thuê.");
        if ("PENDING".equals(order.status())) refreshFromProvider(order);
        return readStatus(userId, orderId);
    }

    @Transactional
    public CallbackResponse acceptCallback(CallbackRequest callback) {
        if (callback == null || callback.data() == null || callback.mac() == null
                || !matchesMac(callback.data(), callback.mac(), key2)) return new CallbackResponse(-1, "mac not equal");
        JsonNode data;
        try { data = jsonMapper.readTree(callback.data()); }
        catch (Exception invalidJson) { return new CallbackResponse(-1, "invalid callback data"); }
        String callbackAppId = data.path("appid").asText("");
        String orderId = data.path("apptransid").asText("");
        long amount = data.path("amount").asLong(-1);
        long transactionId = data.path("zptransid").asLong(-1);
        if (!appId.equals(callbackAppId) || orderId.isBlank() || amount < 0 || transactionId <= 0)
            return new CallbackResponse(-1, "callback data mismatch");
        PaymentOrder order = findOrderById(orderId, true);
        if (order == null || order.amount() != amount) return new CallbackResponse(-1, "order or amount mismatch");
        complete(order, transactionId);
        return new CallbackResponse(1, "success");
    }

    @Scheduled(fixedDelay = 60000)
    @Transactional
    public void expirePendingOrders() {
        List<PaymentOrder> expired = jdbc.query("""
                SELECT id,rental_id,user_id,order_id,amount,status,created_at,expires_at FROM rental_payment_requests
                WHERE status='PENDING' AND expires_at<=CURRENT_TIMESTAMP
                ORDER BY id LIMIT 50 FOR UPDATE SKIP LOCKED
                """, (rs, n) -> mapOrder(rs.getLong("id"), rs.getLong("rental_id"), rs.getLong("user_id"),
                rs.getString("order_id"), rs.getLong("amount"), rs.getString("status"), rs.getTimestamp("created_at"), rs.getTimestamp("expires_at")));
        for (PaymentOrder order : expired) refreshFromProvider(order);
    }

    private void refreshFromProvider(PaymentOrder order) {
        try {
            JsonNode body = queryOrder(order.orderId());
            int returnCode = body.path("returncode").asInt(-1);
            if (returnCode == 1) {
                long paidAmount = body.path("amount").asLong(-1);
                long transactionId = body.path("zptransid").asLong(-1);
                if (paidAmount != order.amount() || transactionId <= 0) {
                    markFailed(order, returnCode);
                    return;
                }
                complete(order, transactionId);
                return;
            }
            boolean processing = body.path("isprocessing").asBoolean(false);
            boolean expired = !order.expiresAt().isAfter(LocalDateTime.now());
            if (!processing && (expired || (returnCode != -49 && returnCode != -117))) markFailed(order, returnCode);
        } catch (Exception ignored) {
            // Keep the order pending if ZaloPay cannot be queried temporarily.
        }
    }

    private Map<String, String> createOrderPayload(long userId, long rentalId, long amount, String appTransId) throws Exception {
        String appUser = Long.toString(userId);
        String appTime = Long.toString(System.currentTimeMillis());
        String amountValue = Long.toString(amount);
        String embedData = jsonMapper.writeValueAsString(Map.of("redirecturl", redirectUrl));
        String item = "[]";
        String description = "LensRent rental " + rentalId;
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("appid", appId);
        payload.put("apptransid", appTransId);
        payload.put("appuser", appUser);
        payload.put("apptime", appTime);
        payload.put("amount", amountValue);
        payload.put("embeddata", embedData);
        payload.put("item", item);
        payload.put("description", description);
        payload.put("bankcode", "zalopayapp");
        payload.put("mac", sign(appId + "|" + appTransId + "|" + appUser + "|" + amountValue + "|" + appTime + "|" + embedData + "|" + item, key1));
        return payload;
    }

    private JsonNode queryOrder(String appTransId) throws Exception {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("appid", appId);
        payload.put("apptransid", appTransId);
        payload.put("mac", sign(appId + "|" + appTransId + "|" + key1, key1));
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(queryOrderEndpoint)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(formEncode(payload), StandardCharsets.UTF_8)).build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IllegalStateException("ZaloPay status query failed.");
        return jsonMapper.readTree(response.body());
    }

    private void complete(PaymentOrder order, long transactionId) {
        int changed = jdbc.update("""
                UPDATE rental_payment_requests SET status='COMPLETED',provider_transaction_id=?,result_code=1,
                    updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'
                """, Long.toString(transactionId), order.id());
        if (changed == 0) return;
        jdbc.update("""
                UPDATE payments SET status='PAID',transaction_code=?,paid_at=CURRENT_TIMESTAMP
                WHERE rental_id=? AND method='ZALOPAY' AND status='PENDING'
                """, Long.toString(transactionId), order.rentalId());
        notifyOwners(order.rentalId());
    }

    private void markFailed(PaymentOrder order, int resultCode) {
        int changed = jdbc.update("""
                UPDATE rental_payment_requests SET status='FAILED',result_code=?,updated_at=CURRENT_TIMESTAMP
                WHERE id=? AND status='PENDING'
                """, resultCode, order.id());
        if (changed == 0) return;
        jdbc.update("UPDATE payments SET status='FAILED' WHERE rental_id=? AND method='ZALOPAY' AND status='PENDING'", order.rentalId());
        int cancelled = jdbc.update("UPDATE rentals SET status='CANCELLED' WHERE id=? AND status='PENDING'", order.rentalId());
        if (cancelled > 0) {
            jdbc.update("""
                    UPDATE products p SET stock=COALESCE(p.stock,0)+items.quantity
                    FROM (SELECT product_id,SUM(quantity)::integer quantity FROM rental_items WHERE rental_id=? GROUP BY product_id) items
                    WHERE p.id=items.product_id
                    """, order.rentalId());
            restoreRentalItemsToCart(order.userId(), order.rentalId());
        }
    }

    private void restoreRentalItemsToCart(long userId, long rentalId) {
        jdbc.update("INSERT INTO carts(user_id) VALUES(?) ON CONFLICT(user_id) DO NOTHING", userId);
        Long cartId = jdbc.queryForObject("SELECT id FROM carts WHERE user_id=?", Long.class, userId);
        jdbc.update("""
                INSERT INTO cart_items(cart_id,product_id,quantity,start_date,end_date,reserved_until)
                SELECT ?,ri.product_id,ri.quantity,ri.start_date,ri.end_date,CURRENT_TIMESTAMP+INTERVAL '10 minutes'
                FROM rental_items ri
                WHERE ri.rental_id=? AND NOT EXISTS (
                    SELECT 1 FROM cart_items ci WHERE ci.cart_id=? AND ci.product_id=ri.product_id
                )
                """, cartId, rentalId, cartId);
    }

    private void notifyOwners(long rentalId) {
        String rentalCode = jdbc.queryForObject("SELECT rental_code FROM rentals WHERE id=?", String.class, rentalId);
        jdbc.update("""
                INSERT INTO user_notifications(user_id,type,title,message,target_url)
                SELECT DISTINCT p.owner_id,'BOOKING','Có đơn thuê mới',
                       'Bạn vừa nhận được yêu cầu thuê '||p.name||' ('||?||').','/owner/bookings'
                FROM rental_items ri JOIN products p ON p.id=ri.product_id WHERE ri.rental_id=?
                """, rentalCode, rentalId);
    }

    private boolean validRedirect(RedirectConfirmation redirect) {
        if (redirect == null || redirect.appId() == null || redirect.appTransId() == null || redirect.pmcId() == null
                || redirect.bankCode() == null || redirect.amount() == null || redirect.discountAmount() == null
                || redirect.status() == null || redirect.checksum() == null) return false;
        try { Long.parseLong(redirect.amount()); Long.parseLong(redirect.discountAmount()); }
        catch (NumberFormatException invalidAmount) { return false; }
        String data = redirect.appId() + "|" + redirect.appTransId() + "|" + redirect.pmcId() + "|"
                + redirect.bankCode() + "|" + redirect.amount() + "|" + redirect.discountAmount() + "|" + redirect.status();
        return appId.equals(redirect.appId()) && matchesMac(data, redirect.checksum(), key2);
    }

    private void verifyMerchantOrder(PaymentOrder order, String redirectAppId, String redirectAmount) {
        try {
            if (!appId.equals(redirectAppId) || Long.parseLong(redirectAmount) != order.amount())
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Số tiền hoặc mã ứng dụng ZaloPay không khớp.");
        } catch (NumberFormatException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số tiền ZaloPay không hợp lệ.");
        }
    }

    private PaymentOrder findOrder(long userId, String orderId, boolean lock) {
        List<PaymentOrder> rows = jdbc.query("""
                SELECT id,rental_id,user_id,order_id,amount,status,created_at,expires_at
                FROM rental_payment_requests WHERE user_id=? AND order_id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs, n) -> mapOrder(rs.getLong("id"), rs.getLong("rental_id"),
                rs.getLong("user_id"), rs.getString("order_id"), rs.getLong("amount"), rs.getString("status"), rs.getTimestamp("created_at"), rs.getTimestamp("expires_at")), userId, orderId);
        return rows.stream().findFirst().orElse(null);
    }

    private PaymentOrder findOrderById(String orderId, boolean lock) {
        List<PaymentOrder> rows = jdbc.query("""
                SELECT id,rental_id,user_id,order_id,amount,status,created_at,expires_at
                FROM rental_payment_requests WHERE order_id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs, n) -> mapOrder(rs.getLong("id"), rs.getLong("rental_id"),
                rs.getLong("user_id"), rs.getString("order_id"), rs.getLong("amount"), rs.getString("status"),
                rs.getTimestamp("created_at"), rs.getTimestamp("expires_at")), orderId);
        return rows.stream().findFirst().orElse(null);
    }

    private RentalPaymentStatus readStatus(long userId, String orderId) {
        return jdbc.queryForObject("""
                SELECT order_id,rental_id,amount,status,created_at FROM rental_payment_requests WHERE user_id=? AND order_id=?
                """, (rs, n) -> new RentalPaymentStatus(rs.getString("order_id"), rs.getLong("rental_id"),
                BigDecimal.valueOf(rs.getLong("amount")), rs.getString("status"), rs.getTimestamp("created_at").toLocalDateTime()), userId, orderId);
    }

    private boolean matchesMac(String data, String received, String key) {
        return MessageDigest.isEqual(sign(data, key).getBytes(StandardCharsets.US_ASCII), received.getBytes(StandardCharsets.US_ASCII));
    }

    private String sign(String data, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) { throw new IllegalStateException("Unable to sign ZaloPay request.", failure); }
    }

    private String formEncode(Map<String, String> values) {
        return values.entrySet().stream().map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
    }

    private boolean isTrustedPaymentUrl(String value) {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && host != null && uri.getUserInfo() == null
                    && (host.equalsIgnoreCase("zalopay.vn") || host.endsWith(".zalopay.vn")
                    || host.equalsIgnoreCase("zalopay.com.vn") || host.endsWith(".zalopay.com.vn"));
        } catch (Exception ignored) { return false; }
    }

    private long wholeVnd(BigDecimal amount) {
        try { return amount.setScale(0, RoundingMode.UNNECESSARY).longValueExact(); }
        catch (ArithmeticException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tổng tiền phải là số nguyên đồng."); }
    }

    private void requireConfigured() {
        if (!enabled || appId.isBlank() || key1.isBlank() || key2.isBlank())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ZaloPay Sandbox chưa được cấu hình.");
    }

    private PaymentOrder mapOrder(long id, long rentalId, long userId, String orderId, long amount, String status,
                                  Timestamp createdAt, Timestamp expiresAt) {
        return new PaymentOrder(id, rentalId, userId, orderId, amount, status, createdAt.toLocalDateTime(), expiresAt.toLocalDateTime());
    }

    public record StartResult(String orderId, String paymentUrl) {}
    private record PaymentOrder(long id, long rentalId, long userId, String orderId, long amount, String status,
                                LocalDateTime createdAt, LocalDateTime expiresAt) {}
}
