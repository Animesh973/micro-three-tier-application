
package com.veridox.service;

import com.veridox.exception.AppException;
import com.veridox.exception.ResourceNotFound;
import com.veridox.model.User;
import com.veridox.repository.UserRepository;
import com.veridox.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {

    private static final SecureRandom OTP_RANDOM = new SecureRandom();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private EmailService emailService;

    @Autowired
    private SnsOtpService snsOtpService;

    @Autowired
    private TokenBlacklistService tokenBlacklistService;

    @Autowired
    private RateLimitingService rateLimitingService;

    // ContractService handles both DynamoDB and S3 deletion.
    @Autowired
    private ContractService contractService;

    // --------------------------------------------------
    // USER LOOKUP
    // --------------------------------------------------

    public boolean emailExists(String email) {
        return userRepository.existsByEmailIgnoreCase(
                normalizeEmail(email)
        );
    }

    public User getUserByEmail(String email) {
        return userRepository.findByEmailIgnoreCase(
                normalizeEmail(email)
        ).orElseThrow(() ->
                new ResourceNotFound("User not found")
        );
    }

    private String normalizeCredential(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalizeEmail(String value) {
        return normalizeCredential(value).toLowerCase(Locale.ROOT);
    }

    private Optional<User> findUserByLoginIdentifierOptional(
            String loginIdentifier) {

        String identifier = normalizeCredential(loginIdentifier);

        if (identifier.isEmpty()) {
            return Optional.empty();
        }

        if (identifier.contains("@")) {
            String email = normalizeEmail(identifier);

            return userRepository.findByEmailIgnoreCase(email)
                    .or(() ->
                            userRepository.findByUsernameIgnoreCase(identifier)
                    );
        }

        return userRepository.findByUsernameIgnoreCase(identifier)
                .or(() ->
                        userRepository.findByEmailIgnoreCase(identifier)
                );
    }

    private User findUserByLoginIdentifier(String loginIdentifier) {
        return findUserByLoginIdentifierOptional(loginIdentifier)
                .orElseThrow(() ->
                        new BadCredentialsException(
                                "Invalid username or password"
                        )
                );
    }

    // --------------------------------------------------
    // USER REGISTRATION
    // --------------------------------------------------

    public String registerUser(User user) {

        if (user.getUsername() != null) {
            user.setUsername(user.getUsername().trim());
        }

        if (user.getEmail() != null) {
            user.setEmail(normalizeEmail(user.getEmail()));
        }

        if (user.getPassword() != null) {
            user.setPassword(
                    passwordEncoder.encode(user.getPassword().trim())
            );
        }

        if (userRepository.existsByEmailIgnoreCase(user.getEmail())) {
            throw new AppException("Error: Email is already in use!");
        }

        if (userRepository.existsByUsernameIgnoreCase(user.getUsername())) {
            throw new AppException("Error: Username is already taken!");
        }

        user.setVerified(false);

        if (user.getRole() == null || user.getRole().isEmpty()) {
            user.setRole("USER");
        }

        User savedUser = userRepository.save(user);

        String subscriptionArn = snsOtpService.ensureEmailSubscription(
                savedUser.getEmail(),
                savedUser.getId(),
                savedUser.getSnsSubscriptionArn()
        );

        if (subscriptionArn != null) {
            savedUser.setSnsSubscriptionArn(subscriptionArn);
            savedUser.setVerified(true);

            userRepository.save(savedUser);

            return "Account created. You can now log in and receive an OTP.";
        }

        return "Account created. Confirm the SNS subscription email sent to your address, then log in to receive an OTP.";
    }

    public void registerOAuthUser(User user) {

        if (user.getUsername() != null) {
            user.setUsername(user.getUsername().trim());
        }

        if (user.getEmail() != null) {
            user.setEmail(normalizeEmail(user.getEmail()));
        }

        if (userRepository.existsByEmailIgnoreCase(user.getEmail())) {
            throw new AppException("Error: Email is already in use!");
        }

        if (userRepository.existsByUsernameIgnoreCase(user.getUsername())) {
            throw new AppException("Error: Username is already taken!");
        }

        user.setVerified(false);

        if (user.getPassword() != null) {
            user.setPassword(
                    passwordEncoder.encode(user.getPassword())
            );
        }

        if (user.getRole() == null || user.getRole().isEmpty()) {
            user.setRole("USER");
        }

        User savedUser = userRepository.save(user);

        String subscriptionArn = snsOtpService.ensureEmailSubscription(
                savedUser.getEmail(),
                savedUser.getId(),
                savedUser.getSnsSubscriptionArn()
        );

        if (subscriptionArn != null) {
            savedUser.setSnsSubscriptionArn(subscriptionArn);
            savedUser.setVerified(true);
            userRepository.save(savedUser);
        }
    }

    // --------------------------------------------------
    // PASSWORD VERIFICATION
    // --------------------------------------------------

    private void verifyPasswordOrUpgradeLegacyHash(
            User user,
            String rawPassword) {

        String exactPassword = rawPassword == null ? "" : rawPassword;
        String trimmedPassword = exactPassword.trim();

        String storedPassword = user.getPassword();

        if (storedPassword == null || storedPassword.isBlank()) {
            throw new BadCredentialsException(
                    "Invalid username or password"
            );
        }

        if (passwordEncoder.matches(exactPassword, storedPassword)) {
            return;
        }

        if (!trimmedPassword.equals(exactPassword)
                && passwordEncoder.matches(trimmedPassword, storedPassword)) {
            return;
        }

        // Upgrade old plain-text passwords.
        if (exactPassword.equals(storedPassword)) {
            user.setPassword(passwordEncoder.encode(exactPassword));
            userRepository.save(user);
            return;
        }

        if (!trimmedPassword.equals(exactPassword)
                && trimmedPassword.equals(storedPassword)) {

            user.setPassword(passwordEncoder.encode(trimmedPassword));
            userRepository.save(user);
            return;
        }

        throw new BadCredentialsException(
                "Invalid username or password"
        );
    }

    // --------------------------------------------------
    // LOGIN AND OTP
    // --------------------------------------------------

    public String loginUser(User loginRequest) {

        User user = findUserByLoginIdentifier(
                loginRequest.getUsername()
        );

        verifyPasswordOrUpgradeLegacyHash(
                user,
                loginRequest.getPassword()
        );

        if (!sendLoginOtp(user)) {
            throw new AppException(
                    "Confirm the SNS subscription email sent to your address, then log in again to receive an OTP."
            );
        }

        return "OTP sent to email";
    }

    public boolean requestOAuthLogin(User user) {
        return sendLoginOtp(user);
    }

    private boolean sendLoginOtp(User user) {

        String subscriptionArn = snsOtpService.ensureEmailSubscription(
                user.getEmail(),
                user.getId(),
                user.getSnsSubscriptionArn()
        );

        if (subscriptionArn == null) {
            return false;
        }

        user.setSnsSubscriptionArn(subscriptionArn);
        user.setVerified(true);

        String otp = String.format(
                Locale.ROOT,
                "%06d",
                OTP_RANDOM.nextInt(1_000_000)
        );

        user.setOtp(otp);
        user.setOtpExpiryTime(
                LocalDateTime.now().plusMinutes(1)
        );

        userRepository.save(user);

        snsOtpService.publishOtpEmail(user.getId(), otp);

        return true;
    }

    public Map<String, String> verifyLoginOtp(
            String username,
            String otp) {

        User user = findUserByLoginIdentifier(username);

        if (user.getOtp() == null ||
                user.getOtpExpiryTime() == null) {

            throw new AppException(
                    "No active OTP request. Please login again."
            );
        }

        if (user.getOtpExpiryTime().isBefore(LocalDateTime.now())) {
            throw new AppException("OTP has expired.");
        }

        if (otp == null || !user.getOtp().equals(otp.trim())) {
            throw new BadCredentialsException("Invalid OTP");
        }

        user.setOtp(null);
        user.setOtpExpiryTime(null);

        userRepository.save(user);

        Map<String, String> result = new ConcurrentHashMap<>();

        result.put("jwt", jwtUtil.generateToken(user.getUsername()));
        result.put("username", user.getUsername());
        result.put("email", user.getEmail());
        result.put("role", user.getRole());

        return result;
    }

    // --------------------------------------------------
    // LOGOUT
    // --------------------------------------------------

    public void logOutUser(
            HttpServletRequest request,
            HttpServletResponse response) {

        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            tokenBlacklistService.blacklistToken(token);
        }

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null) {
            new SecurityContextLogoutHandler().logout(
                    request,
                    response,
                    authentication
            );
        }
    }

    // --------------------------------------------------
    // USER PROFILE
    // --------------------------------------------------

    public User getUserProfile(String username) {

        return userRepository.findByUsernameIgnoreCase(
                normalizeCredential(username)
        ).or(() ->
                userRepository.findByEmailIgnoreCase(
                        normalizeCredential(username)
                )
        ).orElseThrow(() ->
                new ResourceNotFound("User not found")
        );
    }

    // --------------------------------------------------
    // PASSWORD RESET
    // --------------------------------------------------

    public void initiatePasswordReset(String email) {

        User user = getUserByEmail(email);

        String otp = String.format(
                Locale.ROOT,
                "%06d",
                OTP_RANDOM.nextInt(900_000) + 100_000
        );

        user.setOtp(otp);
        user.setOtpExpiryTime(
                LocalDateTime.now().plusMinutes(1)
        );

        userRepository.save(user);

        emailService.sendResetPasswordEmail(
                user.getEmail(),
                otp
        );
    }

    public void verifyOtp(String email, String otp) {

        User user = getUserByEmail(email);

        if (user.getOtp() == null ||
                user.getOtpExpiryTime() == null) {
            throw new AppException(
                    "Invalid request. Please request a new OTP."
            );
        }

        if (user.getOtpExpiryTime().isBefore(LocalDateTime.now())) {
            throw new AppException("OTP expired");
        }

        if (otp == null || !user.getOtp().equals(otp.trim())) {
            throw new BadCredentialsException("Invalid OTP");
        }
    }

    public void resetPassword(
            String email,
            String otp,
            String newPassword) {

        User user = getUserByEmail(email);

        if (user.getOtp() == null ||
                user.getOtpExpiryTime() == null) {

            throw new AppException(
                    "Invalid request. Please request a new OTP."
            );
        }

        if (user.getOtpExpiryTime().isBefore(LocalDateTime.now())) {
            throw new AppException(
                    "OTP has expired. Please request a new one."
            );
        }

        if (otp == null || !user.getOtp().equals(otp.trim())) {
            throw new BadCredentialsException("Invalid OTP");
        }

        if (newPassword == null || newPassword.isBlank()) {
            throw new AppException("New password cannot be empty.");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setOtp(null);
        user.setOtpExpiryTime(null);

        userRepository.save(user);
    }

    // --------------------------------------------------
    // DELETE USER ACCOUNT
    // --------------------------------------------------

    public void deleteUserAccount(
            String username,
            String password) {

        User user = userRepository.findByUsernameIgnoreCase(
                normalizeCredential(username)
        ).orElseThrow(() ->
                new ResourceNotFound("User not found")
        );

        if (password == null ||
                !passwordEncoder.matches(password, user.getPassword())) {

            throw new AppException("Incorrect password.");
        }

        // Remove the user's SNS email subscription.
        snsOtpService.unsubscribeEmail(
                user.getEmail(),
                user.getSnsSubscriptionArn()
        );

        // Delete contract metadata from DynamoDB
        // and PDF/text/analysis objects from S3.
        contractService.deleteAllContractsForUser(
                user.getUsername()
        );

        // Clear the user's DynamoDB rate-limit record.
        rateLimitingService.clearUserRateLimit(
                user.getUsername()
        );

        // Finally delete the user from DynamoDB.
        userRepository.delete(user);
    }
}
