
package it.pagopa.pn.national.registries.integration;

import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ElementDigitalAddress;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ResponseRequestDigitalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.AddressRequestBodyDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.AddressRequestBodyFilterDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetDigitalAddressIniPECRequestBodyDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetDigitalAddressIniPECRequestBodyFilterDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ValidationTestIT extends AbstractNationalRegistriesComponentIT{

    private static final String X_REQUEST_ID = "X-Request-ID";
    private static final String CORRELATION_ID = "inad-practical-reference-validation";
    private static final String BASE_PATH = "/national-registries-private";
    private static final String CX_ID_HEADER = "pn-national-registries-cx-id";
    private static final String VALID_DATE = "2026-01-01T00:00:00Z";
    private static final String VALID_PF_CF = "PLTPLT80A01H501C";
    private static final String VALID_PG_PIVA = "75120855137";
    private static final String CX_ID = "pn-delivery";


    // ================================================================
    // 1. PRACTICAL REFERENCE VALIDATION
    // ================================================================

    /**
     * Verifies that invalid practicalReference values are rejected.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "' OR '1'='1",
            "",
            "   ",
            "A URL injected http://injected.example.test with id URL-apM8A",
            "<script>alert(1)</script>"
    })
    void invalidPracticalReference_returnsBadRequest(String practicalReference) {
        assertInvalidPracticalReference(practicalReference);
    }

    /**
     * Verifies that a practicalReference exceeding the allowed length
     * is rejected before calling the INAD client.
     */
    @Test
    void tooLongPracticalReference_returnsBadRequest() {
        assertInvalidPracticalReference("A".repeat(5000));
    }

    /**
     * Verifies that a numeric practicalReference is accepted and
     * forwarded to the INAD client as a string.
     */
    @Test
    void numericPracticalReference_isAccepted() {
        assertValidPracticalReference(124);
    }

    /**
     * Verifies that a valid string practicalReference is accepted
     * and forwarded unchanged to the INAD client.
     */
    @Test
    void stringPracticalReference_isAccepted() {
        assertValidPracticalReference("PRATICA-123");
    }

    private void assertInvalidPracticalReference(String practicalReference) {
        postInadDigitalAddress(practicalReference)
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist(X_REQUEST_ID);

        verifyNoInteractions(ipaClient, infoCamereClient, inadClient, anprClient);
    }


    private void assertValidPracticalReference(Object practicalReference) {
        String expectedReference = practicalReference.toString();
        when(inadClient.callEService(VALID_PF_CF, expectedReference))
                .thenReturn(Mono.just(inadResponse()));

        postInadDigitalAddress(practicalReference)
                .expectStatus().isOk()
                .expectHeader()
                .valueEquals(X_REQUEST_ID, CORRELATION_ID);

        verify(inadClient).callEService(VALID_PF_CF, expectedReference);
    }

    private static ResponseRequestDigitalAddress inadResponse() {
        ResponseRequestDigitalAddress digitalAddress = new ResponseRequestDigitalAddress();
        ElementDigitalAddress elementDigitalAddress = new ElementDigitalAddress();
        elementDigitalAddress.setDigitalAddress("personal@pec.it");
        elementDigitalAddress.setPracticedProfession(null);
        digitalAddress.setDigitalAddress(List.of(elementDigitalAddress));
        digitalAddress.setCodiceFiscale(AbstractNationalRegistriesComponentIT.VALID_PF_CF);
        return digitalAddress;
    }

    /**
     * Sends an INAD digital address request.
     */
    private WebTestClient.ResponseSpec postInadDigitalAddress(Object practicalReference) {

        return webTestClient.post()
                .uri(BASE_PATH + "/PF/inad/digital-address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "filter", Map.of(
                                "correlationId", CORRELATION_ID,
                                "taxId", VALID_PF_CF,
                                "practicalReference", practicalReference
                        )
                ))
                .exchange();
    }


    // ================================================================
    // 2. CORRELATION ID VALIDATION
    // ================================================================

    /**
     * Verifies that invalid correlationId values are rejected
     * by the INIPEC digital address endpoint.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "<script>alert(document.cookie)</script>",
            "' OR '1'='1",
            "'OR'1'='1",
            "A URL injected http://injected.example.test with id URL-g9W43",
            "http://injected.example.test"
    })
    void iniPecDigitalAddress_invalidCorrelationId_returnsBadRequest(String correlationId) {
        webTestClient.post()
                .uri(BASE_PATH + "/inipec/digital-address")
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(buildIniPecRequest(correlationId))
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist(X_REQUEST_ID);

        verifyNoInteractions(ipaClient, infoCamereClient, inadClient, anprClient);
    }

    /**
     * Verifies that valid correlationId formats are accepted
     * by the INIPEC digital address endpoint.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "NATIONAL_REGISTRY_CALL.IUN_AKTK-JYUK-ZNKG-202610-M-1.RECINDEX_0.DELIVERYMODE_DIGITAL.CONTACTPHASE_CHOOSE_DELIVERY.ATTEMPT_0",
            "NRG_ADDRESS_SERVICE_DESK_OPID-ticket001",
            "3f2b9c1e-8d4a-4b7e-9f10-2c6a5d8e7b31",
            "client:id@domain#1+a=b"
    })
    void iniPecDigitalAddress_validCorrelationId_isAccepted(String correlationId) {
        webTestClient.post()
                .uri(BASE_PATH + "/inipec/digital-address")
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(buildIniPecRequest(correlationId))
                .exchange()
                .expectStatus().isOk()
                .expectHeader()
                .valueEquals(X_REQUEST_ID, correlationId);
    }

    /**
     * Verifies that valid correlationId formats are accepted
     * by the addresses gateway.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "NATIONAL_REGISTRY_CALL.IUN_AKTK-JYUK-ZNKG-202610-M-1.RECINDEX_0.DELIVERYMODE_DIGITAL.CONTACTPHASE_CHOOSE_DELIVERY.ATTEMPT_0",
            "NRG_ADDRESS_SERVICE_DESK_OPID-ticket001",
            "3f2b9c1e-8d4a-4b7e-9f10-2c6a5d8e7b31",
            "client:id@domain#1+a=b"
    })
    void addresses_validCorrelationId_isAccepted(String correlationId) {
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));
        webTestClient.post()
                .uri(BASE_PATH + "/PG/addresses")
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(buildGatewayRequest(correlationId))
                .exchange()
                .expectStatus().isOk()
                .expectHeader()
                .valueEquals(X_REQUEST_ID, correlationId);
    }

    /**
     * Verifies that an invalid correlationId is rejected
     * by the PF addresses gateway.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "<script>alert(document.cookie)</script>",
            "' OR '1'='1",
            "'OR'1'='1",
            "A URL injected http://injected.example.test with id URL-g9W43",
            "http://injected.example.test"
    })
    void addresses_invalidCorrelationId_returnsBadRequest(String correlationId) {
        webTestClient.post()
                .uri(BASE_PATH + "/PF/addresses")
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(buildGatewayRequest(correlationId))
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist(X_REQUEST_ID);

        verifyNoInteractions(ipaClient, infoCamereClient, inadClient, anprClient);
    }

    // ================================================================
    // 3. FILTER OBJECT VALIDATION
    // ================================================================

    /**
     * Verifies that endpoints requiring a filter reject
     * requests with a missing, null or empty filter.
     */
    @ParameterizedTest(name = "body: {0}")
    @ValueSource(strings = {
            "{}",
            "{\"filter\":null}",
            "{\"filter\":{}}"
    })
    void missingNullOrEmptyFilter_returnsBadRequest(String body) {
        assertAll(Stream.of(
                "/inipec/digital-address",
                "/PF/inad/digital-address",
                "/registro-imprese/address",
                "/anpr/address",
                "/agenzia-entrate/legal",
                "/ipa/pec",
                "/agenzia-entrate/tax-id",
                "/infocamere/legal",
                "/PF/addresses",
                "/infocamere/legal-institutions"
        ).map(endpoint -> () -> assertBadRequest(endpoint, body)));
    }

    /**
     * Verifies that a given endpoint rejects an invalid body.
     */
    private void assertBadRequest(String endpoint, String body) {

        webTestClient.post()
                .uri(BASE_PATH + endpoint)
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus()
                .value(status -> assertEquals(
                        HttpStatus.BAD_REQUEST.value(),
                        status,
                        () -> "Unexpected HTTP " + status
                                + " for " + endpoint
                                + " with body " + body
                ));
    }


    // ================================================================
    // 4. REFERENCE REQUEST DATE VALIDATION
    // ================================================================

    /**
     * Verifies that invalid referenceRequestDate values
     * are rejected by all supported endpoints.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "ciao",
            "   ",
            "' OR '1'='1",
            "A URL injected http://injected.example.test with id URL-s1dCA",
            "<script>alert(1)</script>"
    })
    void invalidReferenceRequestDate_returnsBadRequest(String date) {
        assertInvalidReferenceRequestDate(date);
    }

    /**
     * Verifies that a referenceRequestDate exceeding the maximum
     * allowed length is rejected by all supported endpoints.
     */
    @Test
    void invalidReferenceRequestDate_tooLong_returnsBadRequest() {
        assertInvalidReferenceRequestDate("A".repeat(5000));
    }

    /**
     * Verifies that a valid ISO-8601 referenceRequestDate
     * is accepted by all supported endpoints.
     */
    @Test
    void validReferenceRequestDate_iso8601_isAccepted() {
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));
        assertValidReferenceRequestDate();
    }

    /**
     * Executes validation assertions for an invalid
     * referenceRequestDate across all supported endpoints.
     */
    private void assertInvalidReferenceRequestDate(Object date) {
        for (Endpoint endpoint : Endpoint.values()) {
            postReferenceRequestDate(endpoint, date)
                    .expectStatus().isBadRequest()
                    .expectHeader().doesNotExist(X_REQUEST_ID);
        }
    }

    /**
     * Executes validation assertions for a valid
     * referenceRequestDate across all supported endpoints.
     */
    private void assertValidReferenceRequestDate() {
        for (Endpoint endpoint : Endpoint.values()) {
            postReferenceRequestDate(endpoint, ValidationTestIT.VALID_DATE)
                    .expectStatus().isOk()
                    .expectHeader()
                    .valueEquals(X_REQUEST_ID, CORRELATION_ID);
        }
    }

    /**
     * Sends a request containing referenceRequestDate
     * to the selected endpoint.
     */
    private WebTestClient.ResponseSpec postReferenceRequestDate(Endpoint endpoint, Object date) {
        return webTestClient.post()
                .uri(endpoint.path)
                .header(CX_ID_HEADER, CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(endpoint.body(date))
                .exchange();
    }

    /**
     * Supported endpoints for referenceRequestDate validation.
     */
    private enum Endpoint {
        ANPR(BASE_PATH + "/anpr/address"),
        PF_ADDRESSES(BASE_PATH + "/PF/addresses"),
        PG_ADDRESSES(BASE_PATH + "/PG/addresses"),
        PHYSICAL_ADDRESSES(BASE_PATH + "/physical-addresses");

        private final String path;

        Endpoint(String path) {
            this.path = path;
        }

        /**
         * Builds the request body required by the endpoint.
         */
        private Map<String, ?> body(Object date) {

            return switch (this) {

                case ANPR -> Map.of(
                        "filter", Map.of(
                                "correlationId", CORRELATION_ID,
                                "taxId", VALID_PF_CF,
                                "requestReason", "NOTIFICA-123",
                                "referenceRequestDate", date
                        )
                );

                case PF_ADDRESSES, PG_ADDRESSES -> Map.of(
                        "filter", Map.of(
                                "correlationId", CORRELATION_ID,
                                "taxId",
                                this == PF_ADDRESSES
                                        ? VALID_PF_CF
                                        : VALID_PG_PIVA,
                                "domicileType", "PHYSICAL",
                                "referenceRequestDate", date
                        )
                );

                case PHYSICAL_ADDRESSES -> Map.of(
                        "correlationId", CORRELATION_ID,
                        "referenceRequestDate", date,
                        "addresses", List.of(
                                Map.of(
                                        "taxId", VALID_PF_CF,
                                        "recIndex", 0,
                                        "recipientType", "PF"
                                )
                        )
                );
            };
        }
    }


    // ================================================================
    // 5. REQUEST REASON VALIDATION
    // ================================================================

    /**
     * Verifies that invalid requestReason values are rejected
     * by the ANPR address endpoint.
     */
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "A URL injected http://injected.example.test with id URL-6j3ix",
            "' OR '1'='1",
            " "
    })
    void anprAddress_invalidRequestReason_returnsBadRequest(String requestReason) {
        assertInvalidRequestReason(requestReason);
    }

    /**
     * Verifies that a requestReason exceeding the maximum
     * allowed length is rejected.
     */
    @Test
    void anprAddress_tooLongRequestReason_returnsBadRequest() {
        assertInvalidRequestReason("A".repeat(256));
    }

    /**
     * Verifies that a valid string requestReason is accepted
     * and propagated to the ANPR request.
     */
    @Test
    void anprAddress_stringRequestReason_isAccepted() {
        assertValidRequestReason("NOTIFICA-123");
    }

    /**
     * Verifies that a numeric requestReason is accepted
     * and converted to its string representation.
     */
    @Test
    void anprAddress_numericRequestReason_isAccepted() {
        assertValidRequestReason(124);
    }

    /**
     * Executes common assertions for an invalid requestReason.
     */
    private void assertInvalidRequestReason(String requestReason) {
        postAnprAddress(requestReason)
                .expectStatus().isBadRequest()
                .expectHeader().doesNotExist(X_REQUEST_ID);

        verifyNoInteractions(ipaClient, infoCamereClient, inadClient, anprClient);
    }

    /**
     * Executes common assertions for a valid requestReason.
     */
    private void assertValidRequestReason(Object requestReason) {

        when(anprClient.callEService(any())).thenReturn(Mono.just(new RispostaE002OK()));

        postAnprAddress(requestReason)
                .expectStatus().isOk()
                .expectHeader()
                .valueEquals(X_REQUEST_ID, CORRELATION_ID);

        verify(anprClient).callEService(any());
    }

    private WebTestClient.ResponseSpec postAnprAddress(Object requestReason) {

        return webTestClient.post()
                .uri(BASE_PATH + "/anpr/address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "filter", Map.of(
                                "correlationId", CORRELATION_ID,
                                "taxId", VALID_PF_CF,
                                "referenceRequestDate",
                                "2026-01-01T00:00:00Z",
                                "requestReason", requestReason
                        )
                ))
                .exchange();
    }

    protected AddressRequestBodyDto buildGatewayRequest(String correlationId) {
        AddressRequestBodyFilterDto filter = new AddressRequestBodyFilterDto();
        filter.setCorrelationId(correlationId);
        filter.setTaxId(AbstractNationalRegistriesComponentIT.VALID_PF_CF);
        filter.setDomicileType(AddressRequestBodyFilterDto.DomicileTypeEnum.DIGITAL);
        filter.setReferenceRequestDate(Date.from(Instant.parse("2026-10-10T10:15:30Z")));

        AddressRequestBodyDto requestBody = new AddressRequestBodyDto();
        requestBody.setFilter(filter);
        return requestBody;
    }

    protected GetDigitalAddressIniPECRequestBodyDto buildIniPecRequest(String correlationId) {
        GetDigitalAddressIniPECRequestBodyFilterDto filter = new GetDigitalAddressIniPECRequestBodyFilterDto();
        filter.setCorrelationId(correlationId);
        filter.setTaxId(AbstractNationalRegistriesComponentIT.VALID_PG_PIVA);

        GetDigitalAddressIniPECRequestBodyDto requestBody = new GetDigitalAddressIniPECRequestBodyDto();
        requestBody.setFilter(filter);
        return requestBody;
    }
}
