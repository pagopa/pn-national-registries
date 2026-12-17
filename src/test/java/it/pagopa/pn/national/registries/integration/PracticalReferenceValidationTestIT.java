package it.pagopa.pn.national.registries.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class PracticalReferenceValidationTestIT extends AbstractNationalRegistriesComponentIT {

    private static final String CORRELATION_ID = "inad-practical-reference-validation";

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "' OR '1'='1",
            "",
            "   ",
            "A URL injected http://injected.example.test with id URL-apM8A",
            "<script>alert(1)</script>"
    })
    void invalidPracticalReference_returnsBadRequest(String practicalReference) {
        assertInvalid(practicalReference);
    }

    @Test
    void tooLongPracticalReference_returnsBadRequest() {
        assertInvalid("A".repeat(5000));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(ints = 124)
    void numericPracticalReference_isAccepted(int practicalReference) {
        assertValid(practicalReference);
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = "PRATICA-123")
    void stringPracticalReference_isAccepted(String practicalReference) {
        assertValid(practicalReference);
    }

    private void assertInvalid(String practicalReference) {
        postInadDigitalAddress(practicalReference)
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist("X-Request-ID");

        verifyNoInteractions(inadClient);
    }

    private void assertValid(Object practicalReference) {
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
}
