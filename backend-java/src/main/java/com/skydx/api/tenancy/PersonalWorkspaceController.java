package com.skydx.api.tenancy;

import com.skydx.api.tenancy.ProvisioningOutcome.Kind;
import com.skydx.api.web.ApiException;
import com.skydx.api.web.ApiResponse;
import com.skydx.api.web.CorrelationIdFilter;
import com.skydx.api.web.ErrorCode;
import com.skydx.api.web.Uuids;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class PersonalWorkspaceController {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final PersonalWorkspaceProvisioningService service;

    public PersonalWorkspaceController(PersonalWorkspaceProvisioningService service) {
        this.service = service;
    }

    /**
     * POST /api/v1/me/personal-workspace (section 8). There is no request body. The user comes
     * from the verified token, and any user, tenant or workspace ID a client puts in a body or
     * query string is never read (FR-02, BR-07, AT-06, AT-11).
     *
     * <p>201: created, or replayed for a repeated Idempotency-Key (with Idempotent-Replayed:
     * true). 200: the user already had one.
     */
    @PostMapping("/personal-workspace")
    public ResponseEntity<ApiResponse<PersonalWorkspaceView>> provision(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            HttpServletRequest request) {
        UUID key = parseIdempotencyKey(idempotencyKey);
        String correlationId = CorrelationIdFilter.of(request);
        // The JWT decoder only accepts tokens whose subject is a canonical UUID.
        UUID userId = UUID.fromString(jwt.getSubject());

        ProvisioningOutcome outcome = service.provision(userId, key, correlationId);

        ResponseEntity.BodyBuilder response =
                ResponseEntity.status(outcome.kind() == Kind.EXISTING ? HttpStatus.OK : HttpStatus.CREATED);
        if (outcome.kind() == Kind.REPLAYED) {
            response.header(REPLAYED_HEADER, "true");
        }
        return response.body(ApiResponse.of(outcome.workspace(), correlationId));
    }

    private static UUID parseIdempotencyKey(String value) {
        if (value == null || value.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
        }
        return Uuids.parseCanonical(value.strip())
                .orElseThrow(() -> new ApiException(ErrorCode.IDEMPOTENCY_KEY_INVALID));
    }
}
