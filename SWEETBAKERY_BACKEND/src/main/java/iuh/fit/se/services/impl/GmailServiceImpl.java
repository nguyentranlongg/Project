package iuh.fit.se.services.impl;

import iuh.fit.se.dtos.request.ForgetPasswordRequest;
import iuh.fit.se.dtos.request.OtpForgetPasswordVerificationRequest;
import iuh.fit.se.dtos.request.OtpVerificationRequest;
import iuh.fit.se.dtos.response.ForgetPasswordOTPResponse;
import iuh.fit.se.dtos.response.OtpVerificationResponse;
import iuh.fit.se.entities.AccountCredential;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.exceptions.AppException;
import iuh.fit.se.repositories.AccountCredentialRepository;
import iuh.fit.se.services.AuthenticationService;
import iuh.fit.se.services.GmailService;
import iuh.fit.se.services.RedisService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

/**
 * @author : user664dntp
 * @mailto : phatdang19052004@gmail.com
 * @created : 29/11/2025, Saturday
 **/
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class GmailServiceImpl implements GmailService {
    @NonFinal
    @Value("${admin.gmail}")
    String ADMIN_GMAIL;

    JavaMailSender javaMailSender;
    RedisService redisService;
    AccountCredentialRepository accountCredentialRepository;
    AuthenticationService authenticationService;

    @NonFinal
    @Value("${spring.valid-time}")
    long OTP_VALID_TIME;

    TemplateEngine templateEngine;

    private static final String LOGIN_OTP_PREFIX = "otp:login:";

    /** Lấy tài khoản đang đăng nhập (subject của JWT = credential). */
    private AccountCredential currentAccount() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) throw new AppException(HttpCode.UNAUTHENTICATED);
        AccountCredential account = accountCredentialRepository.findByCredential(auth.getName());
        if (account == null) throw new AppException(HttpCode.UNAUTHENTICATED);
        return account;
    }

    /** Email nhận OTP: email của chính người đang đăng nhập; nếu chưa có thì dùng Gmail hệ thống. */
    private String resolveRecipient(AccountCredential account) {
        String email = account.getUser() != null ? account.getUser().getEmail() : null;
        if ((email == null || email.isBlank()) && account.getCredential() != null
                && account.getCredential().contains("@")) {
            email = account.getCredential();
        }
        return (email == null || email.isBlank()) ? ADMIN_GMAIL : email.trim();
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return email;
        String name = email.substring(0, at);
        String visible = name.substring(0, Math.min(2, name.length()));
        return visible + "*".repeat(Math.max(1, name.length() - visible.length())) + email.substring(at);
    }

    @Override
    public OtpVerificationResponse sendOtpTOAdmin() {
        AccountCredential account = currentAccount();
        String recipient = resolveRecipient(account);

        SecureRandom random = new SecureRandom();
        String otp = String.format("%06d", random.nextInt(1_000_000));

        // OTP gắn với từng tài khoản -> OTP của người này không dùng được cho người khác
        redisService.setOtpCustomer(LOGIN_OTP_PREFIX + account.getCredential(), otp, OTP_VALID_TIME, TimeUnit.MINUTES);

        Context context = new Context();
        context.setVariable("otp", otp);
        context.setVariable("expiry", OTP_VALID_TIME);

        String htmlContent = templateEngine.process("email/admin-otp.html", context);

        MimeMessage mime = javaMailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true);
            helper.setFrom(ADMIN_GMAIL);   // Gmail hệ thống (tài khoản SMTP)
            helper.setTo(recipient);       // Gmail của người đang đăng nhập
            helper.setSubject("OTP Verification");
            helper.setText(htmlContent, true);
        } catch (MessagingException e) {
            throw new RuntimeException(e);
        }
        javaMailSender.send(mime);

        // Không trả OTP về client, chỉ trả email đã che bớt
        return OtpVerificationResponse.builder()
                .valid(true)
                .sentTo(maskEmail(recipient))
                .build();
    }

    @Override
    public ForgetPasswordOTPResponse sendOtpToCustomer(ForgetPasswordRequest request) {
        AccountCredential emailAccount = accountCredentialRepository
                .findByCredential(request.getEmail());
        if(emailAccount == null) throw new AppException(HttpCode.EMAIL_NOT_FOUND);

        SecureRandom random = new SecureRandom();
        String otp = String.format("%06d", random.nextInt(1_000_000));

        redisService.setOtpCustomer(request.getEmail(), otp, OTP_VALID_TIME, TimeUnit.MINUTES);

        Context context = new Context();
        context.setVariable("otp", otp);
        context.setVariable("expiry", OTP_VALID_TIME);

        String htmlContent = templateEngine.process("email/customer-otp.html", context);

        MimeMessage mime = javaMailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true);
            helper.setFrom(ADMIN_GMAIL);          // Gmail hệ thống
            helper.setTo(request.getEmail());          // Gmail khách
            helper.setSubject("OTP Quên mật khẩu");
            helper.setText(htmlContent, true);
        } catch (MessagingException e) {
            throw new RuntimeException(e);
        }

        javaMailSender.send(mime);

        return ForgetPasswordOTPResponse.builder()
                .valid(true)
                .email(request.getEmail())
                .build();
    }

    @Override
    public boolean verifyOtp(OtpVerificationRequest request) {
        if (request.getOtp() == null) return false;
        String key = LOGIN_OTP_PREFIX + currentAccount().getCredential();
        String attemptsKey = key + ":attempts";
        String savedOtp = redisService.getByKey(key);
        if (savedOtp == null) return false;
        if (!savedOtp.equals(request.getOtp().trim())) {
            // Chống dò mã: sai quá 5 lần thì huỷ OTP, phải gửi lại mã mới
            String a = redisService.getByKey(attemptsKey);
            int attempts = (a == null ? 0 : Integer.parseInt(a)) + 1;
            if (attempts >= 5) {
                redisService.deleteByKey(key);
                redisService.deleteByKey(attemptsKey);
            } else {
                redisService.setOtpCustomer(attemptsKey, String.valueOf(attempts), OTP_VALID_TIME, TimeUnit.MINUTES);
            }
            return false;
        }
        redisService.deleteByKey(key); // dùng 1 lần
        redisService.deleteByKey(attemptsKey);
        return true;
    }

    @Override
    public OtpVerificationResponse verifyOtpForgetPassword(OtpForgetPasswordVerificationRequest request) {
        String savedOtp = redisService.getByKey(request.getEmail());
        if (savedOtp == null)
            return OtpVerificationResponse.builder()
                    .valid(false)
                    .otp(null)
                    .build();
        boolean valid = savedOtp.equals(request.getOtp());
        String resetToken = null;
        if(valid){
            String email = request.getEmail();
            AccountCredential emailAccount = accountCredentialRepository.findByCredential(email);
            if(emailAccount == null) throw new AppException(HttpCode.EMAIL_NOT_FOUND);
            resetToken = authenticationService.generateAccessToken(emailAccount.getUser(), emailAccount);
            redisService.deleteByKey(request.getEmail());
        }
        return OtpVerificationResponse.builder()
                .valid(valid)
                .otp(valid ? request.getOtp() : null)
                .resetPasswordToken(resetToken)
                .build();
    }
}
