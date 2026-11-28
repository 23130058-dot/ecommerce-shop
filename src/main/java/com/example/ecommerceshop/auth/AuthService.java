package com.example.ecommerceshop.auth;

import com.example.ecommerceshop.auth.AuthDtos.AuthResponse;
import com.example.ecommerceshop.auth.AuthDtos.AuthUserResponse;
import com.example.ecommerceshop.auth.AuthDtos.LoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.RegisterRequest;
import com.example.ecommerceshop.auth.AuthDtos.PhoneCodeRequest;
import com.example.ecommerceshop.auth.AuthDtos.PhoneLoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.PhoneCodeResponse;
import com.example.ecommerceshop.auth.AuthDtos.GoogleLoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetConfirmRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetResponse;
import com.example.ecommerceshop.account.PhoneNumbers;
import com.example.ecommerceshop.notification.EmailSender;
import com.example.ecommerceshop.notification.SmsSender;
import com.example.ecommerceshop.user.User;
import com.example.ecommerceshop.user.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.time.LocalDateTime;
import java.sql.Timestamp;
import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class AuthService {
    private static final Duration TOKEN_LIFETIME = Duration.ofHours(12);
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final JdbcTemplate jdbc;
    private final SmsSender smsSender;
    private final EmailSender emailSender;
    private final JwtDecoder googleIdTokenDecoder;
    private final String googleClientId;
    private static final SecureRandom RANDOM = new SecureRandom();

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder,
                       JdbcTemplate jdbc, SmsSender smsSender,
                       EmailSender emailSender,
                       @Qualifier("googleIdTokenDecoder") JwtDecoder googleIdTokenDecoder,
                       @Value("${app.auth.google-client-id:}") String googleClientId) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.jdbc = jdbc;
        this.smsSender = smsSender;
        this.emailSender = emailSender;
        this.googleIdTokenDecoder = googleIdTokenDecoder;
        this.googleClientId = googleClientId == null ? "" : googleClientId.trim();
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email này đã được đăng ký.");
        }

        String phone = request.phone() == null || request.phone().isBlank() ? null : request.phone().trim();
        User user = new User(request.fullName().trim(), email, passwordEncoder.encode(request.password()), phone);
        return createAuthResponse(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        User user = userRepository.findByEmail(email).orElseThrow(this::invalidCredentials);
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw invalidCredentials();
        }
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản đã bị khóa. Vui lòng liên hệ quản trị viên.");
        }
        return createAuthResponse(user);
    }

    @Transactional
    public PasswordResetResponse requestPasswordReset(PasswordResetRequest request) {
        String email = normalizeEmail(request.email());
        String genericMessage = "Nếu email thuộc tài khoản LensRent, mã xác minh sẽ được gửi đến số điện thoại đã xác minh hoặc email của tài khoản.";
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || !"ACTIVE".equalsIgnoreCase(user.getStatus())) return new PasswordResetResponse(genericMessage);

        Integer recent = jdbc.queryForObject("""
                SELECT COUNT(*) FROM password_reset_tokens
                WHERE user_id=? AND created_at>CURRENT_TIMESTAMP-INTERVAL '30 seconds'
                """, Integer.class, user.getId());
        Integer hourly = jdbc.queryForObject("""
                SELECT COUNT(*) FROM password_reset_tokens
                WHERE user_id=? AND created_at>CURRENT_TIMESTAMP-INTERVAL '1 hour'
                """, Integer.class, user.getId());
        if ((recent != null && recent > 0) || (hourly != null && hourly >= 5)) return new PasswordResetResponse(genericMessage);

        List<String> verifiedPhones = jdbc.query("""
                SELECT u.phone FROM users u
                JOIN account_verifications v ON v.user_id=u.id AND v.verified_phone=u.phone AND v.phone_verified_at IS NOT NULL
                WHERE u.id=? AND u.phone IS NOT NULL AND BTRIM(u.phone)<>''
                """, (rs, n) -> rs.getString("phone"), user.getId());

        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        jdbc.update("UPDATE password_reset_tokens SET used_at=CURRENT_TIMESTAMP WHERE user_id=? AND used_at IS NULL", user.getId());
        jdbc.update("""
                INSERT INTO password_reset_tokens(user_id,token_hash,expires_at,attempts,created_at)
                VALUES(?,?,?,?,CURRENT_TIMESTAMP)
                """, user.getId(), passwordEncoder.encode(code), Timestamp.valueOf(LocalDateTime.now().plusMinutes(10)), 0);

        try {
            if (!verifiedPhones.isEmpty()) {
                try {
                    smsSender.send(verifiedPhones.get(0), "LensRent: ma xac minh dat lai mat khau la " + code
                            + ". Ma co hieu luc trong 10 phut. Khong chia se ma nay.");
                } catch (RuntimeException smsFailure) {
                    if (!emailSender.isConfigured()) throw smsFailure;
                    emailSender.sendText(email, "Mã xác minh đặt lại mật khẩu LensRent",
                            "Mã xác minh của bạn là: " + code + "\nMã có hiệu lực trong 10 phút. Nếu bạn không yêu cầu thao tác này, hãy bỏ qua email.");
                }
            } else {
                emailSender.sendText(email, "Mã xác minh đặt lại mật khẩu LensRent",
                        "Mã xác minh của bạn là: " + code + "\nMã có hiệu lực trong 10 phút. Nếu bạn không yêu cầu thao tác này, hãy bỏ qua email.");
            }
        } catch (RuntimeException deliveryFailure) {
            jdbc.update("UPDATE password_reset_tokens SET used_at=CURRENT_TIMESTAMP WHERE user_id=? AND used_at IS NULL", user.getId());
            log.warn("Unable to deliver password reset challenge for account {}.", user.getId());
        }
        return new PasswordResetResponse(genericMessage);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public PasswordResetResponse confirmPasswordReset(PasswordResetConfirmRequest request) {
        String email = normalizeEmail(request.email());
        List<ResetChallenge> challenges = jdbc.query("""
                SELECT t.id,t.token_hash,t.attempts FROM password_reset_tokens t
                JOIN users u ON u.id=t.user_id
                WHERE LOWER(u.email)=? AND UPPER(u.status)='ACTIVE' AND t.token_hash IS NOT NULL
                  AND t.used_at IS NULL AND t.expires_at>CURRENT_TIMESTAMP
                ORDER BY t.created_at DESC,t.id DESC LIMIT 1 FOR UPDATE OF t
                """, (rs, n) -> new ResetChallenge(rs.getLong("id"), rs.getString("token_hash"), rs.getInt("attempts")), email);
        if (challenges.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã xác minh không hợp lệ hoặc đã hết hạn.");
        ResetChallenge challenge = challenges.get(0);
        if (challenge.attempts() >= 5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã nhập sai quá số lần cho phép. Hãy yêu cầu mã mới.");
        if (!passwordEncoder.matches(request.code(), challenge.tokenHash())) {
            jdbc.update("UPDATE password_reset_tokens SET attempts=attempts+1 WHERE id=?", challenge.id());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã xác minh không hợp lệ hoặc đã hết hạn.");
        }

        jdbc.update("""
                UPDATE users SET password_hash=? WHERE id=(SELECT user_id FROM password_reset_tokens WHERE id=?)
                """, passwordEncoder.encode(request.newPassword()), challenge.id());
        jdbc.update("UPDATE password_reset_tokens SET used_at=CURRENT_TIMESTAMP WHERE user_id=(SELECT user_id FROM password_reset_tokens WHERE id=?) AND used_at IS NULL", challenge.id());
        jdbc.update("DELETE FROM login_phone_codes WHERE phone IN (SELECT phone FROM users WHERE id=(SELECT user_id FROM password_reset_tokens WHERE id=?))", challenge.id());
        return new PasswordResetResponse("Đã đổi mật khẩu. Bạn có thể đăng nhập bằng mật khẩu mới.");
    }

    @Transactional
    public AuthResponse loginWithGoogle(GoogleLoginRequest request) {
        if (googleClientId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Đăng nhập Google chưa sẵn sàng. Hãy cấu hình GOOGLE_CLIENT_ID ở backend.");
        }

        Jwt googleToken;
        try {
            googleToken = googleIdTokenDecoder.decode(request.credential());
        } catch (JwtException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Thông tin đăng nhập Google không hợp lệ hoặc đã hết hạn.");
        }

        String issuer = googleToken.getIssuer() == null ? "" : googleToken.getIssuer().toString();
        if (!List.of("https://accounts.google.com", "accounts.google.com").contains(issuer)
                || !googleToken.getAudience().contains(googleClientId)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ID token Google không dành cho ứng dụng LensRent này.");
        }
        Object verifiedClaim = googleToken.getClaims().get("email_verified");
        if (!(Boolean.TRUE.equals(verifiedClaim) || "true".equalsIgnoreCase(String.valueOf(verifiedClaim)))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Tài khoản Google cần có email đã xác minh.");
        }

        String googleId = googleToken.getSubject();
        String rawEmail = googleToken.getClaimAsString("email");
        if (googleId == null || googleId.isBlank() || rawEmail == null || rawEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google không cung cấp ID hoặc email hợp lệ.");
        }
        String email = normalizeEmail(rawEmail);

        List<PhoneIdentity> linkedAccounts = jdbc.query("""
                SELECT id,full_name,email,role,status FROM users WHERE google_id=?
                """, (rs, n) -> new PhoneIdentity(rs.getLong("id"), rs.getString("full_name"),
                rs.getString("email"), rs.getString("role"), rs.getString("status")), googleId);
        PhoneIdentity identity;
        if (!linkedAccounts.isEmpty()) {
            identity = linkedAccounts.get(0);
        } else {
            User existingAccount = userRepository.findByEmailIgnoreCase(email).orElse(null);
            if (existingAccount == null) {
                String fullName = googleToken.getClaimAsString("name");
                if (fullName == null || fullName.isBlank()) fullName = email.substring(0, email.indexOf('@'));
                User newAccount = new User(fullName, email,
                        passwordEncoder.encode(UUID.randomUUID().toString()), null);
                newAccount.setGoogleId(googleId);
                identity = toIdentity(userRepository.save(newAccount));
            } else {
                if (existingAccount.getGoogleId() != null && !existingAccount.getGoogleId().equals(googleId)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Email này đã được liên kết với một tài khoản Google khác.");
                }
                if (existingAccount.getGoogleId() == null) {
                    int updated = jdbc.update("UPDATE users SET google_id=? WHERE id=? AND google_id IS NULL",
                            googleId, existingAccount.getId());
                    if (updated != 1) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT,
                                "Không thể liên kết Google với tài khoản này. Hãy thử đăng nhập lại.");
                    }
                }
                identity = toIdentity(existingAccount);
            }
        }

        if (!"ACTIVE".equalsIgnoreCase(identity.status())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản đã bị khóa. Vui lòng liên hệ quản trị viên.");
        }
        return createAuthResponse(identity);
    }

    @Transactional
    public PhoneCodeResponse sendPhoneLoginCode(PhoneCodeRequest request) {
        String phone = PhoneNumbers.normalize(request.phone());
        PhoneIdentity identity = findPhoneIdentity(phone);
        if (identity == null || !"ACTIVE".equalsIgnoreCase(identity.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Số này chưa liên kết và xác minh với tài khoản LensRent đang hoạt động. Hãy đăng nhập bằng email, xác minh số trong Cài đặt tài khoản rồi thử lại.");
        }
        Integer recent = jdbc.queryForObject("SELECT COUNT(*) FROM login_phone_codes WHERE phone=? AND created_at>CURRENT_TIMESTAMP-INTERVAL '30 seconds'", Integer.class, phone);
        if (recent != null && recent > 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Vui lòng chờ 30 giây trước khi yêu cầu mã mới.");
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(5);
        jdbc.update("""
                INSERT INTO login_phone_codes(phone,code_hash,expires_at,attempts,created_at)
                VALUES(?,?,?,?,CURRENT_TIMESTAMP)
                ON CONFLICT(phone) DO UPDATE SET code_hash=EXCLUDED.code_hash,expires_at=EXCLUDED.expires_at,
                    attempts=0,created_at=CURRENT_TIMESTAMP
                """, phone, passwordEncoder.encode(code), Timestamp.valueOf(expiresAt), 0);
        smsSender.send(phone, "LensRent: ma dang nhap cua ban la " + code + ". Ma co hieu luc trong 5 phut. Khong chia se ma nay voi bat ky ai.");
        return new PhoneCodeResponse(phone, expiresAt);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public AuthResponse loginWithPhone(PhoneLoginRequest request) {
        String phone = PhoneNumbers.normalize(request.phone());
        List<PhoneChallenge> challenges = jdbc.query("SELECT code_hash,expires_at,attempts FROM login_phone_codes WHERE phone=? FOR UPDATE",
                (rs,n) -> new PhoneChallenge(rs.getString("code_hash"),rs.getTimestamp("expires_at").toLocalDateTime(),rs.getInt("attempts")), phone);
        if (challenges.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hãy yêu cầu mã đăng nhập trước.");
        PhoneChallenge challenge = challenges.get(0);
        if (!challenge.expiresAt().isAfter(LocalDateTime.now())) {
            jdbc.update("DELETE FROM login_phone_codes WHERE phone=?", phone);
            throw new ResponseStatusException(HttpStatus.GONE, "Mã đăng nhập đã hết hạn. Hãy yêu cầu mã mới.");
        }
        if (challenge.attempts() >= 5) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã nhập sai quá số lần cho phép. Hãy yêu cầu mã mới.");
        if (!passwordEncoder.matches(request.code(), challenge.codeHash())) {
            jdbc.update("UPDATE login_phone_codes SET attempts=attempts+1 WHERE phone=?", phone);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Mã đăng nhập không chính xác.");
        }
        PhoneIdentity identity = findPhoneIdentity(phone);
        if (identity == null) throw invalidCredentials();
        if (!"ACTIVE".equalsIgnoreCase(identity.status())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản đã bị khóa. Vui lòng liên hệ quản trị viên.");
        jdbc.update("DELETE FROM login_phone_codes WHERE phone=?", phone);
        return createAuthResponse(identity);
    }

    private PhoneIdentity findPhoneIdentity(String phone) {
        String[] digits = PhoneNumbers.lookupDigits(phone);
        List<PhoneIdentity> matches = jdbc.query("""
                SELECT u.id,u.full_name,u.email,u.role,u.status FROM users u
                JOIN account_verifications v ON v.user_id=u.id AND v.verified_phone=u.phone AND v.phone_verified_at IS NOT NULL
                WHERE regexp_replace(COALESCE(u.phone,''),'[^0-9]','','g') IN (?,?)
                ORDER BY id LIMIT 2
                """, (rs,n) -> new PhoneIdentity(rs.getLong("id"),rs.getString("full_name"),rs.getString("email"),rs.getString("role"),rs.getString("status")), digits[0], digits[1]);
        if (matches.size() > 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Số điện thoại đang được gắn với nhiều tài khoản. Vui lòng liên hệ hỗ trợ.");
        return matches.isEmpty() ? null : matches.get(0);
    }

    private AuthResponse createAuthResponse(User user) {
        return createAuthResponse(new PhoneIdentity(user.getId(), user.getFullName(), user.getEmail(), user.getRole(), user.getStatus()));
    }

    private PhoneIdentity toIdentity(User user) {
        return new PhoneIdentity(user.getId(), user.getFullName(), user.getEmail(), user.getRole(), user.getStatus());
    }

    private AuthResponse createAuthResponse(PhoneIdentity user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("ecommerce-shop")
                .issuedAt(now)
                .expiresAt(now.plus(TOKEN_LIFETIME))
                .subject(user.email())
                .claim("userId", user.id())
                .claim("role", user.role())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AuthResponse(token, "Bearer", TOKEN_LIFETIME.toSeconds(),
                new AuthUserResponse(user.id(), user.fullName(), user.email(), user.role()));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không đúng.");
    }

    private record PhoneIdentity(Long id, String fullName, String email, String role, String status) {}
    private record PhoneChallenge(String codeHash, LocalDateTime expiresAt, int attempts) {}
    private record ResetChallenge(long id, String tokenHash, int attempts) {}
}
