package com.example.ecommerceshop.auth;

import com.example.ecommerceshop.auth.AuthDtos.AuthResponse;
import com.example.ecommerceshop.auth.AuthDtos.LoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.RegisterRequest;
import com.example.ecommerceshop.auth.AuthDtos.PhoneCodeRequest;
import com.example.ecommerceshop.auth.AuthDtos.PhoneCodeResponse;
import com.example.ecommerceshop.auth.AuthDtos.PhoneLoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.GoogleLoginRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetConfirmRequest;
import com.example.ecommerceshop.auth.AuthDtos.PasswordResetResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/phone-code")
    public PhoneCodeResponse phoneCode(@Valid @RequestBody PhoneCodeRequest request) {
        return authService.sendPhoneLoginCode(request);
    }

    @PostMapping("/phone-login")
    public AuthResponse phoneLogin(@Valid @RequestBody PhoneLoginRequest request) {
        return authService.loginWithPhone(request);
    }

    @PostMapping("/google")
    public AuthResponse googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.loginWithGoogle(request);
    }

    @PostMapping("/password-reset/request")
    public PasswordResetResponse requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        return authService.requestPasswordReset(request);
    }

    @PostMapping("/password-reset/confirm")
    public PasswordResetResponse confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        return authService.confirmPasswordReset(request);
    }
}
