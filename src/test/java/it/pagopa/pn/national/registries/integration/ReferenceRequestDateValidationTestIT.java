package it.pagopa.pn.national.registries.integration;

import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.service.AnprService;
import it.pagopa.pn.national.registries.service.GatewayService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class ReferenceRequestDateValidationTestIT extends AbstractNationalRegistriesComponentIT {

    private static final String CORRELATION_ID = "reference-request-date-validation";
    private static final String VALID_DATE = "2026-01-01T00:00:00Z";

    @MockitoBean
    private AnprService anprService;

    @MockitoBean
    private GatewayService gatewayService;

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "ciao",
            "   ",
            "' OR '1'='1",
            "A URL injected http://injected.example.test with id URL-s1dCA",
            "<script>alert(1)</script>"
    })
    void invalidReferenceRequestDate_returnsBadRequest(String date) {
        assertInvalid(date);
    }

    @Test
    void invalidReferenceRequestDate_tooLong_returnsBadRequest() {
        assertInvalid("A".repeat(5000));
    }

    /*@ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(ints = 124)
    void validReferenceRequestDate_number_isAccepted(int date) {
        assertValid(date);
    }*/

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = VALID_DATE)
    void validReferenceRequestDate_iso8601_isAccepted(String date) {
        assertValid(date);
    }

    private void assertInvalid(Object date) {
        for (Endpoint endpoint : Endpoint.values()) {
            post(endpoint, date)
                    .expectStatus().isBadRequest()
                    .expectHeader().doesNotExist("X-Request-ID");
        }
        verifyNoInteractions(anprService, gatewayService);
    }

    private void assertValid(Object date) {
        when(anprService.getAddressANPR(any())).thenAnswer(invocation -> Mono.just(new GetAddressANPROKDto()));
        when(gatewayService.retrieveDigitalOrPhysicalAddressAsync(anyString(), anyString(), any()))
                .thenAnswer(invocation -> Mono.just(new AddressOKDto()));
        when(gatewayService.retrieveSyncPhysicalAddresses(any())).thenAnswer(invocation -> Mono.just(new PhysicalAddressesResponseDto()));

        for (Endpoint endpoint : Endpoint.values()) {
            post(endpoint, date)
                    .expectStatus().isOk()
                    .expectHeader().valueEquals("X-Request-ID", CORRELATION_ID);
        }
    }

    private WebTestClient.ResponseSpec post(Endpoint endpoint, Object date) {
        return webTestClient.post()
                .uri(endpoint.path)
                .header("pn-national-registries-cx-id", CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(endpoint.body(date))
                .exchange();
    }

    private enum Endpoint {
        ANPR("/national-registries-private/anpr/address"),
        PF_ADDRESSES("/national-registries-private/PF/addresses"),
        PG_ADDRESSES("/national-registries-private/PG/addresses"),
        PHYSICAL_ADDRESSES("/national-registries-private/physical-addresses");

        private final String path;

        Endpoint(String path) {
            this.path = path;
        }

        private Map<String, ?> body(Object date) {
            return switch (this) {
                case ANPR -> Map.of("filter", Map.of(
                        "correlationId", CORRELATION_ID, "taxId", VALID_PF_CF,
                        "requestReason", "NOTIFICA-123", "referenceRequestDate", date));
                case PF_ADDRESSES, PG_ADDRESSES -> Map.of("filter", Map.of(
                        "correlationId", CORRELATION_ID, "taxId", this == PF_ADDRESSES ? VALID_PF_CF : VALID_PG_PIVA,
                        "domicileType", "PHYSICAL", "referenceRequestDate", date));
                case PHYSICAL_ADDRESSES -> Map.of(
                        "correlationId", CORRELATION_ID, "referenceRequestDate", date,
                        "addresses", List.of(Map.of("taxId", VALID_PF_CF, "recIndex", 0, "recipientType", "PF")));
            };
        }
    }
}
