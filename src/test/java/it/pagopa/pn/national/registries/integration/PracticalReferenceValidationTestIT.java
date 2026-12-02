package it.pagopa.pn.national.registries.integration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.stream.Stream;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class PracticalReferenceValidationTestIT extends AbstractNationalRegistriesComponentIT {

    private static final String CORRELATION_ID = "inad-practical-reference-validation";

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPracticalReferences")
    void inadDigitalAddress_invalidPracticalReference_returnsBadRequest(String scenario, String practicalReference) {
        postInadDigitalAddress(practicalReference)
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist("X-Request-ID");

        verifyNoInteractions(inadClient);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validPracticalReferences")
    void inadDigitalAddress_validPracticalReference_isAccepted(String scenario, Object practicalReference) {
        String expectedReference = practicalReference.toString();
        when(inadClient.callEService(VALID_PF_CF, expectedReference))
                .thenReturn(Mono.just(inadResponse(VALID_PF_CF, "personal@pec.it", null)));

        postInadDigitalAddress(practicalReference)
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Request-ID", CORRELATION_ID);

        verify(inadClient).callEService(VALID_PF_CF, expectedReference);
    }

    private WebTestClient.ResponseSpec postInadDigitalAddress(Object practicalReference) {
        return webTestClient.post()
                .uri("/national-registries-private/PF/inad/digital-address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("filter", Map.of(
                        "correlationId", CORRELATION_ID,
                        "taxId", VALID_PF_CF,
                        "practicalReference", practicalReference)))
                .exchange();
    }

    private static Stream<Arguments> invalidPracticalReferences() {
        return Stream.of(
                Arguments.of("SQL injection", "' OR '1'='1"),
                Arguments.of("stringa vuota", ""),
                Arguments.of("tre spazi", "   "),
                Arguments.of("5000 caratteri", "A".repeat(5000)),
                Arguments.of("URL", "A URL injected http://injected.example.test with id URL-apM8A"),
                Arguments.of("HTML", "<script>alert(1)</script>")
        );
    }

    private static Stream<Arguments> validPracticalReferences() {
        return Stream.of(
                Arguments.of("numero JSON convertito in stringa", 124),
                Arguments.of("stringa JSON", "PRATICA-123")
        );
    }
}
