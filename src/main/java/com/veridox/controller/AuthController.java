package com.veridox.controller;

import com.veridox.model.User;
import com.veridox.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.veridox.dto.LoginRequest;
import com.veridox.dto.RegisterRequest;
import java.security.Principal;

import java.util.HashMap;
import java.util.Map;
import org.springframework.http.ResponseCookie;
import org.springframework.http.HttpHeaders;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;
    @Autowired
    private com.veridox.util.JwtUtil jwtUtil;

    private boolean isSecureRequest(HttpServletRequest request) {
        // 1. Check Forwarded Protocol (Standard for Load Balancers/Proxies)
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        if (forwardedProto != null && !forwardedProto.isBlank()) {
            return "https".equalsIgnoreCase(forwardedProto);
        }

        // 2. Check current request status (Standard Spring/Servlet check)
        if (request.isSecure()) {
            return true;
        }

        // 3. Check Origin/Referer as fallback (Only if they are HTTPS)
        String origin = request.getHeader("Origin");
        if (origin != null && origin.startsWith("https://")) {
            return true;
        }

        String referer = request.getHeader("Referer");
        return referer != null && referer.startsWith("https://");
    }

    private ResponseCookie buildJwtCookie(HttpServletRequest request, String token, long maxAgeSeconds) {
        boolean secure = isSecureRequest(request);
        return ResponseCookie.from("jwtToken", token)
                .httpOnly(true)
                .secure(secure)
                .path("/")
                .maxAge(maxAgeSeconds)
                .sameSite(secure ? "None" : "Lax")
                .build();
    }


    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@RequestBody @Valid RegisterRequest request) {
            User user = new User();
            user.setUsername(request.getUsername());
            user.setEmail(request.getEmail());
            user.setPassword(request.getPassword());
            user.setRole(request.getRole()); // Service handles default "USER" if null
            String result = authService.registerUser(user);
           return ResponseEntity.ok(Map.of("message", result));
    }
    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@RequestBody @Valid LoginRequest loginRequest) {
            // Validate input
            if (loginRequest.getUsername() == null || loginRequest.getUsername().trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Username is required"));
            }
            if (loginRequest.getPassword() == null || loginRequest.getPassword().trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Password is required"));
            }
            
            User user = new User();
            user.setUsername(loginRequest.getUsername().trim());
            user.setPassword(loginRequest.getPassword());
            String message = authService.loginUser(user);
            Map<String, String> response = new HashMap<>();
            response.put("message", message);
            response.put("status", "OTP_Sent Successfully");
            return ResponseEntity.ok(response);
    }
    @PostMapping("/login/verify")
    public ResponseEntity<?> verifyLogin(@RequestParam String username, @RequestParam String otp, HttpServletRequest request) {
            Map<String, String> loginResult = authService.verifyLoginOtp(username, otp);
            String jwt = loginResult.get("jwt");
            ResponseCookie jwtCookie = buildJwtCookie(request, jwt, 24 * 60 * 60);

            Map<String, Object> response = new HashMap<>();
            response.put("message", "Login Successful");
            response.put("user", Map.of(
                    "username", loginResult.get("username"),
                    "email", loginResult.get("email"),
                    "role", loginResult.get("role")
            ));
            return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, jwtCookie.toString())
                .body(response);
         }
    @PostMapping("/logout")
    public ResponseEntity<String> logoutUser(HttpServletRequest request, HttpServletResponse response) {
        authService.logOutUser(request, response);
        ResponseCookie deleteCookie = buildJwtCookie(request, "", 0);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, deleteCookie.toString())
                .body("Logout Successful");
    }

    @GetMapping("/profile")
    public ResponseEntity<?> getUserProfile(Principal principal) {
        if (principal == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        }
        User user = authService.getUserProfile(principal.getName());
        // Return only safe fields (avoid sending password/otp)
        Map<String, String> response = new HashMap<>();
        response.put("username", user.getUsername());
        response.put("email", user.getEmail());
        response.put("role", user.getRole());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/forgot-password/send-otp")
    public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        authService.initiatePasswordReset(email);
        return ResponseEntity.ok(Map.of("message", "Reset Password Successfully"));
    }
    @PostMapping("/forgot-password/verify-otp")
    public ResponseEntity<?> verifyForgotOtp(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        String otp = request.get("otp");
        authService.verifyOtp(email, otp);
        return ResponseEntity.ok(Map.of("message", "OTP Verified Successfully"));
    }
    @PostMapping("/forgot-password/reset")
    public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        String otp = request.get("otp");
        String newPassword = request.get("newPassword");
        authService.resetPassword(email, otp, newPassword);
        return ResponseEntity.ok(Map.of("message", "Password reset successfully. You can now login."));
    }
    @PostMapping("/oauth-complete")
    public ResponseEntity<?> completeOAuthRegistration(
            @RequestBody com.veridox.dto.OAuth2CompleteRequest request) {
        // 1. Verify the temp token matches the email (Security Check)
        if (!jwtUtil.validateToken(request.getTempToken(), request.getEmail())) {
            return ResponseEntity.status(401).body(Map.of("error", "Invalid or expired registration session."));
        }

        // If a previous attempt already created the user, continue through the OTP flow.
        if (authService.emailExists(request.getEmail())) {
            User existingUser = authService.getUserByEmail(request.getEmail());
            if (authService.requestOAuthLogin(existingUser)) {
                return ResponseEntity.accepted().body(Map.of(
                        "message", "OTP sent to your email.",
                        "status", "OTP_SENT",
                        "username", existingUser.getUsername()));
            }
            return ResponseEntity.accepted().body(Map.of(
                    "message", "Confirm the SNS subscription email sent to your address, then sign in again.",
                    "status", "SUBSCRIPTION_CONFIRMATION_PENDING"));
        }

        // 3. Determine Password (User provided OR Dummy)
        String finalPassword = (request.getPassword() != null && !request.getPassword().isEmpty())
                ? request.getPassword()
                : java.util.UUID.randomUUID().toString();

        // 4. Create User
        User user = new User();
        user.setUsername(request.getUsername());
        user.setEmail(request.getEmail());
        user.setPassword(finalPassword);
        user.setRole("USER");

        // 5. Save User
        authService.registerOAuthUser(user);

        return ResponseEntity.accepted().body(Map.of(
                "message", "Confirm the SNS subscription email sent to your address, then sign in with Google to receive an OTP.",
                "status", "SUBSCRIPTION_CONFIRMATION_PENDING"));
    }
    @PostMapping("/delete-account")
    public ResponseEntity<?> deleteMyAccount(@RequestBody Map<String, String> request, Principal principal) {
        // Extract data
        String password = request.get("password");
        String username = principal.getName(); // Get the username securely from the JWT token

        try {
            // Call the service to perform the deletion
            authService.deleteUserAccount(username, password);

            return ResponseEntity.ok(Map.of("message", "Account deleted successfully."));
        } catch (RuntimeException e) {
            // Return 401 Unauthorized if password is wrong
            // We use 401 or 400 depending on the specific error, but 401 is good for auth failures
            return ResponseEntity.status(400).body(Map.of("message", e.getMessage()));
        }
    }
}
