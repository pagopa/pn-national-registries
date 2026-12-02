package it.pagopa.pn.national.registries.integration;

import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.client.pdnd.PdndClient;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class RequestReasonValidationTestIT extends AbstractNationalRegistriesComponentIT {

    private static final String CORRELATION_ID = "anpr-request-reason-validation";

    @MockitoBean
    private PdndClient pdndClient;

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequestReasons")
    void anprAddress_invalidRequestReason_returnsBadRequest(String scenario, Object requestReason) {
        postAnprAddress(requestReason)
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist("X-Request-ID");

        verifyNoInteractions(anprClient, pdndClient);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validRequestReasons")
    void anprAddress_validRequestReason_isAccepted(String scenario, Object requestReason) {
        when(anprClient.callEService(any()))
                .thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));

        postAnprAddress(requestReason)
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Request-ID", CORRELATION_ID);

        verify(anprClient).callEService(argThat(request ->
                requestReason.toString().equals(request.getDatiRichiesta().getMotivoRichiesta())));
        verifyNoInteractions(pdndClient);
    }

    private WebTestClient.ResponseSpec postAnprAddress(Object requestReason) {
        return webTestClient.post()
                .uri("/national-registries-private/anpr/address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("filter", Map.of(
                        "correlationId", CORRELATION_ID,
                        "taxId", VALID_PF_CF,
                        "referenceRequestDate", "2026-01-01T00:00:00Z",
                        "requestReason", requestReason)))
                .exchange();
    }

    private static Stream<Arguments> validRequestReasons() {
        return Stream.of(
                Arguments.of("stringa JSON", "NOTIFICA-123"),
                Arguments.of("numero JSON convertito in stringa", 124)
        );
    }

    private static Stream<Arguments> invalidRequestReasons() {
        return Stream.of(
                Arguments.of("HTML", "<script>alert(1)</script>"),
                Arguments.of("URL", "A URL injected http://injected.example.test with id URL-6j3ix"),
                Arguments.of("SQL injection", "' OR '1'='1"),
                Arguments.of("oltre 255 caratteri", "A".repeat(256)),
                Arguments.of("solo spazi", " ")
        );
    }
}
