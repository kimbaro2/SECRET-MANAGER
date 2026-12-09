package kr.co.route;

import jakarta.servlet.http.HttpServletRequest;
import kr.co.domains.wsm.KvListResult;
import kr.co.domains.wsm.KvLookup;
import kr.co.domains.wsm.KvMutation;
import kr.co.domains.wsm.KvRegistration;
import kr.co.domains.wsm.SshSign;
import kr.co.domains.wsm.TokenIssue;
import kr.co.domains.wsm.Wsm;
import kr.co.http.CallContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@RestController
public class Routing {
    private final Wsm wsm;

    public Routing(Wsm wsm) {
        this.wsm = wsm;
    }

    @GetMapping(value = "/", produces = MediaType.TEXT_PLAIN_VALUE)
    public String root() {
        return "Hello, World!";
    }

    @GetMapping("/json/kotlinx-serialization")
    public java.util.Map<String, String> hello() {
        return java.util.Map.of("hello", "world");
    }

    @PostMapping("/api/v1/auth/token")
    public ResponseEntity<?> token(@RequestBody AuthMessages.TokenRequest request) {
        return switch (wsm.issueToken(request.clientId())) {
            case TokenIssue.Issued issued -> ResponseEntity.ok(new AuthMessages.TokenResponse(issued.token()));
            case TokenIssue.Blank blank -> ResponseEntity.badRequest().build();
            case TokenIssue.Unregistered unregistered -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        };
    }

    @GetMapping("/api/v1/auth/client")
    public ResponseEntity<?> client() {
        String clientId = wsm.client(subject());
        if (clientId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(new AuthMessages.ClientResponse(clientId));
    }

    @GetMapping("/api/v1/secrets/kv")
    public ResponseEntity<?> kvPaths(HttpServletRequest request) {
        return switch (wsm.allKvPaths(call(request))) {
            case KvListResult.Listed listed -> ResponseEntity.ok(new AuthMessages.KvPathListResponse(listed.paths()));
            case KvListResult.Forbidden forbidden -> ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            case KvListResult.Failed failed -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        };
    }

    @PostMapping("/api/v1/secrets/kv")
    public ResponseEntity<?> register(HttpServletRequest request, @RequestBody AuthMessages.KvReadRequest body) {
        return switch (wsm.register(call(request), body.kvPath())) {
            case KvRegistration.Stored stored -> ResponseEntity.ok(new AuthMessages.KvReadResponse(stored.path()));
            case KvRegistration.Invalid invalid -> ResponseEntity.badRequest().build();
            case KvRegistration.Missing missing -> ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            case KvRegistration.Failed failed -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        };
    }

    @GetMapping("/api/v1/secrets/kv/{kv_path}")
    public ResponseEntity<?> lookup(@PathVariable("kv_path") String kvPath) {
        return switch (wsm.lookup(kvPath)) {
            case KvLookup.Found found -> ResponseEntity.ok(new AuthMessages.KvSnapshotResponse(found.path(), found.data()));
            case KvLookup.Invalid invalid -> ResponseEntity.badRequest().build();
            case KvLookup.Missing missing -> ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        };
    }

    @PostMapping("/api/v1/secrets/kv/{kv_path}")
    public ResponseEntity<?> create(HttpServletRequest request, @PathVariable("kv_path") String kvPath, @RequestBody JsonNode body) {
        if (!(body instanceof ObjectNode data)) {
            return ResponseEntity.badRequest().build();
        }
        KvMutation changed = wsm.create(call(request), kvPath, data);
        if (changed instanceof KvMutation.Changed created) {
            return ResponseEntity.status(HttpStatus.CREATED).body(new AuthMessages.KvReadResponse(created.path()));
        }
        return ResponseEntity.status(mutationStatus(changed)).build();
    }

    @PutMapping("/api/v1/secrets/kv/{kv_path}")
    public ResponseEntity<?> update(HttpServletRequest request, @PathVariable("kv_path") String kvPath, @RequestBody JsonNode body) {
        if (!(body instanceof ObjectNode data)) {
            return ResponseEntity.badRequest().build();
        }
        KvMutation changed = wsm.update(call(request), kvPath, data);
        if (changed instanceof KvMutation.Changed updated) {
            return ResponseEntity.ok(new AuthMessages.KvReadResponse(updated.path()));
        }
        return ResponseEntity.status(mutationStatus(changed)).build();
    }

    @DeleteMapping("/api/v1/secrets/kv/{kv_path}")
    public ResponseEntity<?> delete(HttpServletRequest request, @PathVariable("kv_path") String kvPath) {
        KvMutation changed = wsm.delete(call(request), kvPath);
        if (changed instanceof KvMutation.Changed deleted) {
            return ResponseEntity.ok(new AuthMessages.KvReadResponse(deleted.path()));
        }
        return ResponseEntity.status(mutationStatus(changed)).build();
    }

    @PostMapping("/api/v1/ssh-certificates")
    public ResponseEntity<?> ssh(@RequestBody AuthMessages.SshCertificateRequest request) {
        return switch (wsm.signSsh(request.target())) {
            case SshSign.Signed signed -> ResponseEntity.ok(new AuthMessages.SshCertificateResponse(signed.privateKey(), signed.signedKey()));
            case SshSign.Invalid invalid -> ResponseEntity.badRequest().build();
            case SshSign.Forbidden forbidden -> ResponseEntity.status(HttpStatus.FORBIDDEN).build();
            case SshSign.Failed failed -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        };
    }

    private static String subject() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null ? null : authentication.getName();
    }

    private static CallContext call(HttpServletRequest request) {
        Object value = request.getAttribute(CallContext.ATTRIBUTE);
        if (value instanceof CallContext context) {
            return context;
        }
        return CallContext.background();
    }

    private static HttpStatus mutationStatus(KvMutation mutation) {
        return switch (mutation) {
            case KvMutation.Changed changed -> HttpStatus.CREATED;
            case KvMutation.Invalid invalid -> HttpStatus.BAD_REQUEST;
            case KvMutation.Missing missing -> HttpStatus.NOT_FOUND;
            case KvMutation.Forbidden forbidden -> HttpStatus.FORBIDDEN;
            case KvMutation.Conflict conflict -> HttpStatus.CONFLICT;
            case KvMutation.Failed failed -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
