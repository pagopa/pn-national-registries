package it.pagopa.pn.national.registries.integration.physical;

import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.AddressOKDto;
import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * POST /national-registries-private/{PF|PG}/addresses con domicileType PHYSICAL:
 * il Gateway accoda la richiesta, il consumer la elabora con ANPR (PF) o Registro Imprese (PG)
 * e salva l'esito su pn-NationalRegistriesRequests (campo resultPayload).
 * <p>
 * I client di ANPR e Registro Imprese sono mockati. La coda di input reale è usata solo nei test "E2E".
 */
class PhysicalGatewayAsyncAddressesTestIT extends AbstractNationalRegistriesComponentIT {

    @Test
    void PF_Anpr_Found_PersistsWorkedRequestWithPhysicalAddress() {
        String correlationId = newCorrelationId("async-pf-ok");
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));
        AddressOKDto response = postAsyncPhysicalRequestOnRealQueue("PF", VALID_PF_CF, correlationId);
        consume(capturedGatewayInput(correlationId));

        assertEquals(correlationId, response.getCorrelationId());
        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertWorkedRequest(request, "PF", "ANPR");
        assertNotNull(attribute(request, "originalResponse"));

        GatewayResponse result = readResultPayload(request);
        assertEquals(CX_ID, result.getClientId());
        CodeSqsDto payload = result.getPayload();
        assertEquals(correlationId, payload.getCorrelationId());
        assertEquals("ANPR", payload.getRegistry());
        assertEquals("PHYSICAL", payload.getAddressType());
        assertNull(payload.getError());
        assertNotNull(payload.getPhysicalAddress());
        assertEquals("VIA ROMA 10", payload.getPhysicalAddress().getAddress());
        assertEquals("00100", payload.getPhysicalAddress().getZip());
        assertEquals("Roma", payload.getPhysicalAddress().getMunicipality());
        assertEquals("RM", payload.getPhysicalAddress().getProvince());

        verifyNoInteractions(infoCamereClient);
    }

    @Test
    void PF_Anpr_NotFound_PersistsWorkedRequestWithoutPhysicalAddress() {
        String correlationId = newCorrelationId("async-pf-not-found");
        when(anprClient.callEService(any())).thenReturn(Mono.error(anprNotFoundException()));

        submitAndConsume("PF", VALID_PF_CF, correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertWorkedRequest(request, "PF", "ANPR");
        CodeSqsDto payload = readResultPayload(request).getPayload();
        assertEquals("ANPR", payload.getRegistry());
        assertEquals("PHYSICAL", payload.getAddressType());
        assertNull(payload.getPhysicalAddress());
    }

    @Test
    void PF_Anpr_ResponseWithoutResidenceForRequestedTaxId_PersistsRequestWithoutPhysicalAddress() {
        String correlationId = newCorrelationId("async-pf-no-residence");
        RispostaE002OK otherSubject = anprResponse(OTHER_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100");
        when(anprClient.callEService(any())).thenReturn(Mono.just(otherSubject));

        submitAndConsume("PF", VALID_PF_CF, correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertWorkedRequest(request, "PF", "ANPR");
        assertNull(readResultPayload(request).getPayload().getPhysicalAddress());
    }

    @Test
    void PF_Anpr_BadRequest_PersistsErrorRequestWithoutResult() {
        String correlationId = newCorrelationId("async-pf-400");
        when(anprClient.callEService(any())).thenReturn(Mono.error(
                WebClientResponseException.create(400, "Bad Request", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8)));

        submitAndConsume("PF", VALID_PF_CF, correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("ERROR", attribute(request, "status"));
        assertEquals("ANPR", attribute(request, "registry"));
        assertNull(attribute(request, "resultPayload"));
    }

    @Test
    void PF_Anpr_TechnicalError_IsPropagatedAndNothingIsPersisted() {
        String correlationId = newCorrelationId("async-pf-technical");
        RuntimeException technicalError = new RuntimeException("ANPR unavailable");
        when(anprClient.callEService(any())).thenReturn(Mono.error(technicalError));

        postAsyncPhysicalRequest("PF", VALID_PF_CF, correlationId);
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> consume(capturedGatewayInput(correlationId)));

        assertSame(technicalError, thrown.getCause() != null ? thrown.getCause() : thrown);
        assertTrue(findRequests(correlationId).isEmpty());
    }

    @Test
    void PF_Anpr_MissingReferenceRequestDate_PersistsErrorRequestWithoutCallingAnpr() {
        String correlationId = newCorrelationId("async-pf-no-date");

        consume(PnAddressGatewayEvent.Payload.builder()
                .correlationId(correlationId)
                .taxId(VALID_PF_CF)
                .domicileType("PHYSICAL")
                .recipientType("PF")
                .pnNationalRegistriesCxId(CX_ID)
                .build());

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("ERROR", attribute(request, "status"));
        assertEquals("ANPR", attribute(request, "registry"));
        verifyNoInteractions(anprClient);
    }

    // ---------------------------------------------------------------- PG / Registro Imprese

    @Test
    void PG_RegistroImprese_Found_PersistsWorkedRequestWithPhysicalAddress() {
        String correlationId = newCorrelationId("async-pg-ok");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA))
                .thenReturn(Mono.just(registroImpreseAddress(VALID_PG_PIVA, "VIA", "Milano", "25", "Milano", "MI", "20100")));

        postAsyncPhysicalRequest("PG", VALID_PG_PIVA, correlationId);
        consume(capturedGatewayInput(correlationId));

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertWorkedRequest(request, "PG", "REGISTRO_IMPRESE");
        assertEquals(VALID_PG_PIVA, attribute(request, "taxId"));
        assertNotNull(attribute(request, "originalResponse"));

        GatewayResponse result = readResultPayload(request);
        assertEquals(CX_ID, result.getClientId());
        CodeSqsDto payload = result.getPayload();
        assertEquals(correlationId, payload.getCorrelationId());
        assertEquals("REGISTRO_IMPRESE", payload.getRegistry());
        assertEquals("PHYSICAL", payload.getAddressType());
        assertNotNull(payload.getPhysicalAddress());
        assertEquals("VIA Milano 25", payload.getPhysicalAddress().getAddress());
        assertEquals("20100", payload.getPhysicalAddress().getZip());
        assertEquals("Milano", payload.getPhysicalAddress().getMunicipality());
        assertEquals("MI", payload.getPhysicalAddress().getProvince());
        assertEquals("IT", payload.getPhysicalAddress().getForeignState());

        verifyNoInteractions(anprClient);
    }

    @Test
    void PG_RegistroImprese_ForeignAddress_PersistsForeignState() {
        String correlationId = newCorrelationId("async-pg-foreign");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA))
                .thenReturn(Mono.just(registroImpreseAddress(VALID_PG_PIVA, "AVENUE", "EUROPA", "5", "Bruxelles", "BE", "1000", "BE")));

        submitAndConsume("PG", VALID_PG_PIVA, correlationId);

        CodeSqsDto payload = readResultPayload(findSingleRequest(correlationId)).getPayload();
        assertEquals("AVENUE EUROPA 5", payload.getPhysicalAddress().getAddress());
        assertEquals("BE", payload.getPhysicalAddress().getForeignState());
    }

    @Test
    void PG_RegistroImprese_WithoutLegalAddress_PersistsWorkedRequestWithoutPhysicalAddress() {
        String correlationId = newCorrelationId("async-pg-no-address");
        AddressRegistroImprese notFound = new AddressRegistroImprese();
        notFound.setCf(VALID_PG_PIVA);
        notFound.setCode("ERR_00");
        notFound.setDescription("Sede not found");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.just(notFound));

        submitAndConsume("PG", VALID_PG_PIVA, correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertWorkedRequest(request, "PG", "REGISTRO_IMPRESE");
        CodeSqsDto payload = readResultPayload(request).getPayload();
        assertEquals("REGISTRO_IMPRESE", payload.getRegistry());
        assertNull(payload.getPhysicalAddress());
    }

    @Test
    void PG_RegistroImprese_BadRequest_PersistsErrorRequestWithoutResult() {
        String correlationId = newCorrelationId("async-pg-400");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.error(
                WebClientResponseException.create(400, "Bad Request", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8)));

        submitAndConsume("PG", VALID_PG_PIVA, correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("ERROR", attribute(request, "status"));
        assertEquals("REGISTRO_IMPRESE", attribute(request, "registry"));
        assertNull(attribute(request, "resultPayload"));
    }

    @Test
    void PG_RegistroImprese_TechnicalError_IsPropagatedAndNothingIsPersisted() {
        String correlationId = newCorrelationId("async-pg-technical");
        RuntimeException technicalError = new RuntimeException("Registro Imprese unavailable");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.error(technicalError));

        postAsyncPhysicalRequest("PG", VALID_PG_PIVA, correlationId);
        RuntimeException thrown = assertThrows(RuntimeException.class, () -> consume(capturedGatewayInput(correlationId)));

        assertSame(technicalError, thrown.getCause() != null ? thrown.getCause() : thrown);
        assertTrue(findRequests(correlationId).isEmpty());
    }

    @Test
    void Gateway_MissingCxId_ReturnsBadRequestAndDoesNotEnqueue() {
        postGatewayAddresses("PF", VALID_PF_CF, newCorrelationId("async-no-cx"), false)
                .expectStatus().isBadRequest();

        verify(sqsService, never()).pushToInputQueue(any());
    }

    @Test
    void Consumer_InvalidTaxId_FailsWithoutCallingRegistriesNorPersisting() {
        String correlationId = newCorrelationId("async-invalid-tax-id");

        PnNationalRegistriesException thrown = assertThrows(PnNationalRegistriesException.class, () -> consume(PnAddressGatewayEvent.Payload.builder()
                .correlationId(correlationId)
                .taxId("INVALID")
                .referenceRequestDate(new Date())
                .domicileType("PHYSICAL")
                .recipientType("PF")
                .pnNationalRegistriesCxId(CX_ID)
                .build()));

        assertEquals(400, thrown.getStatusCode().value());
        assertTrue(findRequests(correlationId).isEmpty());
        verifyNoInteractions(anprClient, infoCamereClient);
    }

    @Test
    void E2E_PF_RequestTravelsThroughInputQueueAndIsPersisted() {
        String correlationId = newCorrelationId("e2e-pf");
        when(anprClient.callEService(any())).thenReturn(Mono.just(anprResponse(VALID_PF_CF, "VIA", "ROMA", "10", "Roma", "RM", "00100")));

        AddressOKDto response = postAsyncPhysicalRequestOnRealQueue("PF", VALID_PF_CF, correlationId);
        PnAddressGatewayEvent.Payload queued = receiveInputMessage(correlationId)
                .orElseGet(() -> fail("Input queue message not found for " + correlationId));

        assertEquals(correlationId, response.getCorrelationId());
        assertEquals(VALID_PF_CF, queued.getTaxId());
        assertEquals("PF", queued.getRecipientType());
        assertEquals("PHYSICAL", queued.getDomicileType());
        assertEquals(CX_ID, queued.getPnNationalRegistriesCxId());
        assertNotNull(queued.getReferenceRequestDate());

        consume(queued);

        assertEquals("VIA ROMA 10", readResultPayload(findSingleRequest(correlationId)).getPayload().getPhysicalAddress().getAddress());
    }

    @Test
    void E2E_PG_RequestTravelsThroughInputQueueAndIsPersisted() {
        String correlationId = newCorrelationId("e2e-pg");
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA))
                .thenReturn(Mono.just(registroImpreseAddress(VALID_PG_PIVA, "VIA", "MILANO", "20", "Milano", "MI", "20100")));

        postAsyncPhysicalRequestOnRealQueue("PG", VALID_PG_PIVA, correlationId);
        PnAddressGatewayEvent.Payload queued = receiveInputMessage(correlationId)
                .orElseGet(() -> fail("Input queue message not found for " + correlationId));

        assertEquals("PG", queued.getRecipientType());

        consume(queued);

        assertEquals("VIA MILANO 20", readResultPayload(findSingleRequest(correlationId)).getPayload().getPhysicalAddress().getAddress());
    }

    private void assertWorkedRequest(Map<String, AttributeValue> request, String recipientType, String registry) {
        assertEquals("WORKED", attribute(request, "status"));
        assertEquals(registry, attribute(request, "registry"));
        assertEquals(registry + "#WORKED", attribute(request, "registryStatus"));
        assertEquals(recipientType, attribute(request, "recipientType"));
        assertEquals("PHYSICAL", attribute(request, "domicileType"));
        assertEquals(CX_ID, attribute(request, "clientId"));
        assertNull(attribute(request, "nextRegistry"));
        assertNotNull(request.get("ttl"));
    }
}
