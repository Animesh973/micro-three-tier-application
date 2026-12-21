package com.veridox;

import com.veridox.controller.AuthController;
import com.veridox.dto.LoginRequest;
import com.veridox.model.User;
import com.veridox.service.AuthService;
import com.veridox.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

//@SpringBootTest
@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
public class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc; // Simulates Postman

    @MockitoBean
    private AuthService authService; // Fake Service

    @Autowired
    private ObjectMapper objectMapper; // Converts Objects to JSON
    @MockitoBean
    private JwtUtil jwtUtil;
    @MockitoBean
    private com.veridox.service.UserDetailsServiceImpl userDetailsService;

    @MockitoBean
    private com.veridox.service.TokenBlacklistService tokenBlacklistService;
    @Test
    public void testLoginSuccess() throws Exception {
        // 1. SETUP: Prepare Request
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setUsername("animesh");
        loginRequest.setPassword("password123");

        // Mock the service response
        when(authService.loginUser(any())).thenReturn("OTP sent to email");

        // 2. ACTION & ASSERT: Perform POST request
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk()); // Expect HTTP 200 OK
    }

    @Test
    public void testLoginVerify_ReturnsCookieAndUserPayload() throws Exception {
        Map<String, String> verifyResult = new HashMap<>();
        verifyResult.put("jwt", "mocked-jwt");
        verifyResult.put("username", "animesh");
        verifyResult.put("email", "animesh@example.com");
        verifyResult.put("role", "USER");

        when(authService.verifyLoginOtp(eq("animesh"), eq("123456"))).thenReturn(verifyResult);

        mockMvc.perform(post("/api/auth/login/verify")
                        .param("username", "animesh")
                        .param("otp", "123456"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("jwtToken"))
                .andExpect(cookie().value("jwtToken", "mocked-jwt"))
                .andExpect(jsonPath("$.message").value("Login Successful"))
                .andExpect(jsonPath("$.user.username").value("animesh"))
                .andExpect(jsonPath("$.user.email").value("animesh@example.com"))
                .andExpect(jsonPath("$.user.role").value("USER"));
    }
    @Test
    public void testResetPasswordEndpoint_Success() throws Exception {
        // 1. SETUP: Mock the service call to do nothing (void)
        doNothing().when(authService).resetPassword("test@example.com", "123456", "newPass");

        // 2. Prepare JSON Request
        Map<String, String> requestMap = new HashMap<>();
        requestMap.put("email", "test@example.com");
        requestMap.put("otp", "123456");
        requestMap.put("newPassword", "newPass");

        String jsonContent = objectMapper.writeValueAsString(requestMap);

        // 3. ACTION: Hit the API
        mockMvc.perform(post("/api/auth/forgot-password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonContent))
                .andExpect(status().isOk()) // Expect 200 OK
                .andExpect(jsonPath("$.message").value("Password reset successfully. You can now login."));
    }
    @Test
    public void testRegister_DebugError() throws Exception {
        // 1. SETUP: Create JSON
        String jsonRequest = """
            {
                "username": "DebugUser",
                "email": "DebugUser@gmail.com",
                "password": "pass"
            }
        """;

        // ✅ FIX: Tell the Fake Service to return a String, not null
        when(authService.registerUser(any())).thenReturn("Verification code sent!");

        // 2. ACTION: Hit the API
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonRequest))
                .andExpect(status().isOk()); // Now it will be 200 OK
    }

    @Test
    public void testRegister_WhenRequiredFieldsMissing_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    public void testLogin_WhenRequiredFieldsMissing_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
    @Test
    public void testCompleteOAuthRegistration_NewUser_RequiresSnsConfirmation() throws Exception {
        String tempToken = "dummy-temp-token";
        String email = "newuser@example.com";
        String username = "newuser";

        Mockito.when(jwtUtil.validateToken(tempToken, email)).thenReturn(true);
        Mockito.when(authService.emailExists(email)).thenReturn(false);
        Mockito.doNothing().when(authService).registerOAuthUser(any(User.class));

        String requestPayload = """
            {
                "tempToken": "dummy-temp-token",
                "email": "newuser@example.com",
                "username": "newuser",
                "password": "securepassword123"
            }
        """;

        mockMvc.perform(post("/api/auth/oauth-complete")
                        .header("X-Forwarded-Proto", "https")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestPayload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("SUBSCRIPTION_CONFIRMATION_PENDING"))
                .andExpect(jsonPath("$.message").value(
                        "Confirm the SNS subscription email sent to your address, then sign in with Google to receive an OTP."))
                .andExpect(header().doesNotExist("Set-Cookie"));

        Mockito.verify(authService, Mockito.times(1)).registerOAuthUser(any(User.class));
    }

    @Test
    public void testCompleteOAuthRegistration_ExistingUser_SendsOtpAfterConfirmedSubscription() throws Exception {
        String tempToken = "dummy-temp-token";
        String email = "existing@example.com";
        User user = new User();
        user.setUsername("existing");
        user.setEmail(email);

        Mockito.when(jwtUtil.validateToken(tempToken, email)).thenReturn(true);
        Mockito.when(authService.emailExists(email)).thenReturn(true);
        Mockito.when(authService.getUserByEmail(email)).thenReturn(user);
        Mockito.when(authService.requestOAuthLogin(user)).thenReturn(true);

        String requestPayload = """
            {
                "tempToken": "dummy-temp-token",
                "email": "existing@example.com",
                "username": "existing",
                "password": "securepassword123"
            }
        """;

        mockMvc.perform(post("/api/auth/oauth-complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestPayload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("OTP_SENT"))
                .andExpect(jsonPath("$.username").value("existing"))
                .andExpect(header().doesNotExist("Set-Cookie"));

        Mockito.verify(authService).requestOAuthLogin(user);
    }
}
