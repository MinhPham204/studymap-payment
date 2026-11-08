package com.techmap.payment;

import com.techmap.payment.infrastructure.config.PaymentJwtAuthoritiesConverter;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentJwtAuthoritiesConverterTest {
    private final PaymentJwtAuthoritiesConverter converter = new PaymentJwtAuthoritiesConverter();

    @Test
    void mapsKeycloakRealmRolesToAuthorities() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("ADMIN", "TEACHER"))).build();

        assertThat(converter.convert(jwt)).extracting("authority").containsExactly("ADMIN", "TEACHER");
    }

    @Test
    void missingRealmRolesProducesNoAuthorities() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .claim("sub", "test-user").build();

        assertThat(converter.convert(jwt)).isEmpty();
    }
}
