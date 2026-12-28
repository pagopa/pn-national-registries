package it.pagopa.pn.national.registries.integration.physical;

import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * POST /national-registries-private/physical-addresses: risposta sincrona con un elemento per destinatario
 * (PF -> ANPR, PG -> Registro Imprese). I risultati sono abbinati tramite recIndex perché l'ordine non è garantito.
 */
class PhysicalGatewaySyncAddressesTestIT extends AbstractNationalRegistriesComponentIT {

    private WebTestClient.ResponseSpec postPhysicalAddresses(String correlationId, String... recipients) {
        return webTestClient.post()
                .uri("/national-registries-private/physical-addresses")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"correlationId":"%s","referenceRequestDate":"%s","addresses":[%s]}
                        """.formatted(correlationId, REFERENCE_REQUEST_DATE, String.join(",", recipients)))
                .exchange();
    }

    private static String recipient(int recIndex, String recipientType, String taxId) {
        return "{\"recIndex\":%d,\"recipientType\":\"%s\",\"taxId\":\"%s\"}".formatted(recIndex, recipientType, taxId);
    }

    private static PnNationalRegistriesException downstreamError(HttpStatus status) {
        return new PnNationalRegistriesException(status.getReasonPhrase(), status.value(), status.getReasonPhrase(),
                HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8, Object.class);
    }

    @Test
    void MixedRecipients_ReturnsPhysicalAddressForEachRecipientAndPersistsPfRequest() {
        String correlationId = newCorrelationId("sync-mixed");
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA))
                .thenReturn(Mono.just(registroImpreseAddress(VALID_PG_PIVA, "VIA", "Milano", "25", "Milano", "MI", "20100")));

        postPhysicalAddresses(correlationId, recipient(0, "PF", VALID_PF_CF), recipient(1, "PG", VALID_PG_PIVA))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.correlationId").isEqualTo(correlationId)
                .jsonPath("$.addresses.length()").isEqualTo(2)
                .jsonPath("$.addresses[?(@.recIndex==0)].registry").isEqualTo("ANPR")
                .jsonPath("$.addresses[?(@.recIndex==0)].physicalAddress.address").isEqualTo("VIA ROMA 10")
                .jsonPath("$.addresses[?(@.recIndex==0)].physicalAddress.zip").isEqualTo("00100")
                .jsonPath("$.addresses[?(@.recIndex==0)].physicalAddress.municipality").isEqualTo("Roma")
                .jsonPath("$.addresses[?(@.recIndex==0)].physicalAddress.province").isEqualTo("RM")
                .jsonPath("$.addresses[?(@.recIndex==1)].registry").isEqualTo("REGISTRO_IMPRESE")
                .jsonPath("$.addresses[?(@.recIndex==1)].physicalAddress.address").isEqualTo("VIA Milano 25")
                .jsonPath("$.addresses[?(@.recIndex==1)].physicalAddress.zip").isEqualTo("20100")
                .jsonPath("$.addresses[?(@.recIndex==1)].physicalAddress.municipality").isEqualTo("Milano")
                .jsonPath("$.addresses[?(@.recIndex==1)].physicalAddress.province").isEqualTo("MI");

        // Le due richieste condividono correlationId: la riga attesa è presente per entrambi i registri
        assertTrue(findRequests(correlationId).size() >= 1);
    }

    @Test
    void Pf_Anpr_Found_PersistsWorkedRequest() {
        String correlationId = newCorrelationId("sync-pf");
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));

        postPhysicalAddresses(correlationId, recipient(3, "PF", VALID_PF_CF))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses.length()").isEqualTo(1)
                .jsonPath("$.addresses[0].recIndex").isEqualTo(3)
                .jsonPath("$.addresses[0].error").doesNotExist();

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("WORKED", attribute(request, "status"));
        assertEquals("ANPR", attribute(request, "registry"));
        assertEquals("PF", attribute(request, "recipientType"));
        assertEquals("PHYSICAL", attribute(request, "domicileType"));
        assertEquals(VALID_PF_CF, attribute(request, "taxId"));
        verifyNoInteractions(infoCamereClient);
    }

    @Test
    void Pf_Anpr_NotFound_ReturnsElementWithoutAddressAndWithoutError() {
        when(anprClient.callEService(any())).thenReturn(Mono.error(anprNotFoundException()));

        postPhysicalAddresses(newCorrelationId("sync-pf-not-found"), recipient(0, "PF", VALID_PF_CF))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses[0].recIndex").isEqualTo(0)
                .jsonPath("$.addresses[0].physicalAddress").doesNotExist()
                .jsonPath("$.addresses[0].error").doesNotExist();
    }

    @Test
    void Pg_RegistroImprese_WithoutLegalAddress_ReturnsElementWithoutPhysicalAddress() {
        AddressRegistroImprese withoutAddress = new AddressRegistroImprese();
        withoutAddress.setCf(VALID_PG_PIVA);
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.just(withoutAddress));

        postPhysicalAddresses(newCorrelationId("sync-pg-no-address"), recipient(0, "PG", VALID_PG_PIVA))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses[0].recIndex").isEqualTo(0)
                .jsonPath("$.addresses[0].error").doesNotExist()
                .jsonPath("$.addresses[0].physicalAddress.address").doesNotExist();
    }

    @Test
    void Pf_Anpr_TooManyRequests_ReturnsErrorOnlyForThatRecipient() {
        when(anprClient.callEService(any())).thenReturn(Mono.error(downstreamError(HttpStatus.TOO_MANY_REQUESTS)));
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA))
                .thenReturn(Mono.just(registroImpreseAddress(VALID_PG_PIVA, "VIA", "Milano", "25", "Milano", "MI", "20100")));

        postPhysicalAddresses(newCorrelationId("sync-429"), recipient(0, "PF", VALID_PF_CF), recipient(1, "PG", VALID_PG_PIVA))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses[?(@.recIndex==0)].error").isEqualTo("DOWNSTREAM_TOO_MANY_REQUESTS")
                .jsonPath("$.addresses[?(@.recIndex==0)].errorStatus").isEqualTo(429)
                .jsonPath("$.addresses[?(@.recIndex==1)].error").doesNotExist()
                .jsonPath("$.addresses[?(@.recIndex==1)].physicalAddress.address").isEqualTo("VIA Milano 25");
    }

    @Test
    void Pg_RegistroImprese_TechnicalError_ReturnsDownstreamRequestErrorWithStatus500() {
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.error(new RuntimeException("Registro Imprese unavailable")));

        postPhysicalAddresses(newCorrelationId("sync-pg-500"), recipient(0, "PG", VALID_PG_PIVA))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses[0].registry").isEqualTo("REGISTRO_IMPRESE")
                .jsonPath("$.addresses[0].error").isEqualTo("DOWNSTREAM_REQUEST_ERROR")
                .jsonPath("$.addresses[0].errorStatus").isEqualTo(500);
    }

    @Test
    void Pf_Anpr_TechnicalError_ReturnsDownstreamRequestErrorWithStatus500() {
        when(anprClient.callEService(any())).thenReturn(Mono.error(new RuntimeException("ANPR unavailable")));

        postPhysicalAddresses(newCorrelationId("sync-pf-500"), recipient(0, "PF", VALID_PF_CF))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.addresses[0].registry").isEqualTo("ANPR")
                .jsonPath("$.addresses[0].error").isEqualTo("DOWNSTREAM_REQUEST_ERROR")
                .jsonPath("$.addresses[0].errorStatus").isEqualTo(500);
    }

    @Test
    void EmptyAddresses_ReturnsBadRequest() {
        postPhysicalAddresses(newCorrelationId("sync-empty"))
                .expectStatus().isBadRequest();

        verifyNoInteractions(anprClient, infoCamereClient);
    }

    @Test
    void InvalidTaxId_ReturnsBadRequestWithoutCallingRegistries() {
        postPhysicalAddresses(newCorrelationId("sync-invalid-tax-id"), recipient(0, "PF", "INVALID"))
                .expectStatus().isBadRequest();

        verifyNoInteractions(anprClient, infoCamereClient);
    }
}
