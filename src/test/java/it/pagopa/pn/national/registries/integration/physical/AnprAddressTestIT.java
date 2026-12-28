package it.pagopa.pn.national.registries.integration.physical;

import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * POST /national-registries-private/anpr/address: endpoint puntuale ANPR (solo indirizzo di residenza).
 * Il client ANPR è mockato; i test di composizione indirizzo cambiano la modalità a runtime sulla config condivisa.
 */
class AnprAddressTestIT extends AbstractNationalRegistriesComponentIT {

    private WebTestClient.ResponseSpec postAnprAddress(String taxId, String correlationId, String referenceRequestDate) {
        String date = referenceRequestDate == null ? "" : ",\"referenceRequestDate\":\"" + referenceRequestDate + "\"";
        return webTestClient.post()
                .uri("/national-registries-private/anpr/address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"filter":{"requestReason":"test","taxId":"%s","correlationId":"%s"%s}}
                        """.formatted(taxId, correlationId, date))
                .exchange();
    }

    private WebTestClient.BodyContentSpec getAddress(RispostaE002OK anprResponse) {
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse));
        return postAnprAddress(VALID_PF_CF, newCorrelationId("anpr"), REFERENCE_REQUEST_DATE)
                .expectStatus().isOk()
                .expectBody();
    }

    @Test
    void Found_ReturnsResidentialAddressAndSendsExpectedRequestToAnpr() {
        String correlationId = newCorrelationId("anpr-found");
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));

        postAnprAddress(VALID_PF_CF, correlationId, REFERENCE_REQUEST_DATE)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.clientOperationId").isNotEmpty()
                .jsonPath("$.residentialAddresses.length()").isEqualTo(1)
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10")
                .jsonPath("$.residentialAddresses[0].zip").isEqualTo("00100")
                .jsonPath("$.residentialAddresses[0].municipality").isEqualTo("Roma")
                .jsonPath("$.residentialAddresses[0].province").isEqualTo("RM");

        ArgumentCaptor<RichiestaE002> captor = ArgumentCaptor.forClass(RichiestaE002.class);
        verify(anprClient).callEService(captor.capture());
        String sent = String.valueOf(captor.getValue());
        assertTrue(sent.contains("C001"), sent);
        assertTrue(sent.contains(correlationId), sent);
        assertTrue(sent.contains("2026-10-10"), sent);
    }

    @Test
    void NotFound_ReturnsNotFound() {
        when(anprClient.callEService(any())).thenReturn(Mono.error(anprNotFoundException()));

        postAnprAddress(VALID_PF_CF, newCorrelationId("anpr-404"), REFERENCE_REQUEST_DATE)
                .expectStatus().isNotFound();
    }

    @Test
    void TechnicalError_ReturnsServerError() {
        when(anprClient.callEService(any())).thenReturn(Mono.error(new RuntimeException("ANPR unavailable")));

        postAnprAddress(VALID_PF_CF, newCorrelationId("anpr-500"), REFERENCE_REQUEST_DATE)
                .expectStatus().is5xxServerError();
    }

    @Test
    void MissingReferenceRequestDate_ReturnsBadRequestWithoutCallingAnpr() {
        postAnprAddress(VALID_PF_CF, newCorrelationId("anpr-no-date"), null)
                .expectStatus().isBadRequest();

        verifyNoInteractions(anprClient);
    }

    @Test
    void InvalidTaxId_ReturnsBadRequestWithoutCallingAnpr() {
        postAnprAddress("INVALID", newCorrelationId("anpr-invalid"), REFERENCE_REQUEST_DATE)
                .expectStatus().isBadRequest();

        verifyNoInteractions(anprClient);
    }

    @Test
    void MultipleSubjects_UsesOnlyTheOneMatchingRequestedTaxId() {
        RispostaE002OK requested = anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100");
        RispostaE002OK other = anprResponse(OTHER_PF_CF, "VIA", "MILANO", "99", "Milano", "MI", "20100");
        assertNotNull(requested.getListaSoggetti());
        assertNotNull(requested.getListaSoggetti().getDatiSoggetto());
        assertNotNull(other.getListaSoggetti());
        assertNotNull(other.getListaSoggetti().getDatiSoggetto());
        requested.getListaSoggetti().setDatiSoggetto(java.util.List.of(
                other.getListaSoggetti().getDatiSoggetto().getFirst(),
                requested.getListaSoggetti().getDatiSoggetto().getFirst()));

        getAddress(requested)
                .jsonPath("$.residentialAddresses.length()").isEqualTo(1)
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10")
                .jsonPath("$.residentialAddresses[0].municipality").isEqualTo("Roma");
    }

    @Test
    void OnlyOtherTaxIdInResponse_ReturnsNoResidentialAddress() {
        getAddress(anprResponse(OTHER_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0]").doesNotExist();
    }

    @Test
    void Minimal_Metric_AppendsMetricAfterCivicNumber() {
        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", null, "A", null, null, null, null, null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10");
    }

    @Test
    void Minimal_SncProgressive_AppendsSnc() {
        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "22", "B", null, "SNC", null, null, null, null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 22/B");
    }

    @Test
    void Minimal_ColorAndScala_GoToAddressDetails() {
        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", null, null, null, "1", "A", null, null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10")
                .jsonPath("$.residentialAddresses[0].addressDetail").isEqualTo("ROSSO Scala A");
    }

    @Test
    void Minimal_ComplexAddress_MapsAllOptionalFields() {
        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", null, null, null, "2", "B", "C", "Presso Palazzo Centrale", "Roma Capitale", "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].addressDetail").isEqualTo("NERO Scala B Scala est. C")
                .jsonPath("$.residentialAddresses[0].at").isEqualTo("Presso Palazzo Centrale")
                .jsonPath("$.residentialAddresses[0].municipalityDetails").isEqualTo("Roma Capitale");
    }

    @Test
    void Minimal_VeryLongStreetName_IsDroppedToRespectMaxLength() {
        String longStreet = "DEI SANTI APOSTOLI MARTIRI E CONFESSORI DELLA FEDE CRISTIANA";
        getAddress(anprResponse(VALID_PF_CF, "VIA", longStreet, "100", "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").value(address -> {
                    assertNotNull(address);
                    assertTrue(address.toString().length() <= 44, address.toString());
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLD", "UNKNOWN"})
    void CompositionMode_Old_AndUnknownFallback_UsesOnlyScalaAsDetails(String mode) {
        setAnprCompositionMode(mode);

        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "B", null, null, "1", "A", "EST", null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10/B")
                .jsonPath("$.residentialAddresses[0].addressDetail").isEqualTo("A");
    }

    @ParameterizedTest
    @ValueSource(strings = {"OLD_MINIMAL", "MINIMAL", "FULL"})
    void CompositionMode_ExtendedDetails(String mode) {
        setAnprCompositionMode(mode);

        getAddress(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "B", null, null, "1", "A", "EST", null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").isEqualTo("VIA ROMA 10/B")
                .jsonPath("$.residentialAddresses[0].addressDetail").value(details -> {
                    String text = String.valueOf(details);
                    assertTrue(text.contains("ROSSO"), text);
                    assertTrue(text.contains("Scala A"), text);
                    if ("FULL".equals(mode)) {
                        assertTrue(text.contains("Scala est. EST"), text);
                    }
                });
    }

    @Test
    void CompositionMode_Full_RespectsMaxAddressLength() {
        setAnprCompositionMode("FULL");
        String longStreet = "DEI SANTI APOSTOLI MARTIRI E CONFESSORI DELLA FEDE CRISTIANA";

        getAddress(anprResponse(VALID_PF_CF, "VIA", longStreet, "100", "B", null, null, null, null, null, null, null, "Roma", "RM", "00100"))
                .jsonPath("$.residentialAddresses[0].address").value(address -> {
                    assertNotNull(address);
                    assertTrue(address.toString().length() <= 44, address.toString());
                });
    }
}
