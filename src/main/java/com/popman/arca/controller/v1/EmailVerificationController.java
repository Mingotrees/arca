package com.popman.arca.controller.v1;

import com.popman.arca.dto.v1.auth.EmailVerificationRequest;
import com.popman.arca.dto.v1.auth.ResendVerificationRequest;
import com.popman.arca.dto.v1.common.ApiErrorResponse;
import com.popman.arca.dto.v1.common.MessageResponse;
import com.popman.arca.service.recovery.RecoveryClientIpResolver;
import com.popman.arca.service.verification.EmailVerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@ApiResponse(responseCode = "400", description = "Invalid request or invalid/expired verification token",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResponse.class)))
@ApiResponse(responseCode = "429", description = "Verification email/client-IP budget exhausted",
        headers = @Header(name = "Retry-After", description = "Seconds until retry", schema = @Schema(type = "integer", format = "int64")),
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResponse.class)))
@ApiResponse(responseCode = "503", description = "Email verification not configured/enabled",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiErrorResponse.class)))
public class EmailVerificationController {
    private final EmailVerificationService verification;
    private final RecoveryClientIpResolver clients;

    public EmailVerificationController(EmailVerificationService verification, RecoveryClientIpResolver clients) {
        this.verification = verification;
        this.clients = clients;
    }

    @PostMapping("/verify-email")
    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @Operation(summary = "Verify email address", description = "Anonymous. Submit the 43-character token from the emailed verification URL fragment.")
    @ApiResponse(responseCode = "200", description = "Email verified; sign in now",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MessageResponse.class)))
    public ResponseEntity<MessageResponse> verify(@Valid @RequestBody EmailVerificationRequest body, HttpServletRequest request) {
        verification.verify(body.token(), clients.resolve(request));
        return ResponseEntity.ok(new MessageResponse("Email verified successfully. You can now sign in."));
    }

    @PostMapping("/resend-verification")
    @io.swagger.v3.oas.annotations.security.SecurityRequirements
    @Operation(summary = "Resend verification email", description = "Anonymous. Always returns the same accepted message regardless of account state.")
    @ApiResponse(responseCode = "202", description = "Generic acknowledgment; no token/account details",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MessageResponse.class)))
    public ResponseEntity<MessageResponse> resend(@Valid @RequestBody ResendVerificationRequest body, HttpServletRequest request) {
        verification.resend(body.email(), clients.resolve(request));
        return ResponseEntity.accepted().body(new MessageResponse("If the account requires verification, a new confirmation link will be sent."));
    }
}
