package kr.skct.practice.auth;

import kr.skct.practice.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Configuration(boolean googleEnabled) {}
    public record Csrf(String token) {}

    private final AuthUserRepository users;
    private final boolean googleEnabled;

    public AuthController(AuthUserRepository users,
                          @Value("${app.auth.google.enabled:false}") boolean googleEnabled) {
        this.users = users;
        this.googleEnabled = googleEnabled;
    }

    @GetMapping("/configuration")
    public Configuration configuration() {
        return new Configuration(googleEnabled);
    }

    @GetMapping("/csrf")
    public Csrf csrf(CsrfToken token) {
        return new Csrf(token.getToken());
    }

    @GetMapping("/me")
    public AuthUserRepository.User me(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof OidcUser user)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        return users.findGoogle(user.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "사용자 정보를 찾지 못했습니다."));
    }
}
