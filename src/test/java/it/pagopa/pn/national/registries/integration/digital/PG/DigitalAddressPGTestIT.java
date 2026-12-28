package it.pagopa.pn.national.registries.integration.digital.PG;

import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Test di integrazione del gateway per gli indirizzi digitali PG.
 */
class DigitalAddressPGTestIT extends AbstractNationalRegistriesComponentIT {

    private static final String DIGITAL = "DIGITAL";

    /** Invia una richiesta PG DIGITAL e consuma il messaggio dalla coda reale. */
    private void submitAndConsume(String correlationId) {
        submitFromRealQueueAndConsume("PG", VALID_PG_PIVA, correlationId, DIGITAL);
    }

    /** IPA trovato: persiste WORKED e l'indirizzo digitale nel payload. */
    @Test
    void Ipa_Found_PersistsWorkedRequestWithDigitalAddress() {
        String correlationId = newCorrelationId("dig-ipa-ok");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.just(ipaFoundResponse("pg@pec.it")));

        submitAndConsume(correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertIPAWorkedRequest(request);
        assertNotNull(attribute(request, "originalResponse"));

        GatewayResponse result = readResultPayload(request);
        assertEquals(CX_ID, result.getClientId());
        CodeSqsDto payload = result.getPayload();
        assertEquals(correlationId, payload.getCorrelationId());
        assertEquals("IPA", payload.getRegistry());
        assertEquals(DIGITAL, payload.getAddressType());
        assertNull(payload.getError());
        assertEquals(1, payload.getDigitalAddress().size());
        assertEquals("pg@pec.it", payload.getDigitalAddress().getFirst().getAddress());
        assertEquals("IMPRESA", payload.getDigitalAddress().getFirst().getRecipient());
        assertEquals("PEC", payload.getDigitalAddress().getFirst().getType());

        verify(ipaClient).callEServiceWS23(eq(VALID_PG_PIVA), any());
        verifyNoInteractions(infoCamereClient, inadClient);
    }

    /** IPA trova risultati multipli: utilizza la PEC restituita da WS05. */
    @Test
    void Ipa_MultipleResults_UsesWs05AddressAndDoesNotCallOtherRegistries() {
        String correlationId = newCorrelationId("dig-ipa-ws05");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.just(ipaTwoResultsResponse()));
        when(ipaClient.callEServiceWS05(eq("cod-amm-1"), any()))
                .thenReturn(Mono.just(ipaWs05FoundResponse("ws05@pec.it")));

        submitAndConsume(correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertIPAWorkedRequest(request);
        assertEquals("ws05@pec.it", readResultPayload(request)
                .getPayload().getDigitalAddress().getFirst().getAddress());

        verify(ipaClient).callEServiceWS05(eq("cod-amm-1"), any());
        verifyNoInteractions(infoCamereClient, inadClient);
    }

    /** IPA HTTP 400: persiste ERROR senza resultPayload. */
    @Test
    void Ipa_BadRequestFromClient_PersistsErrorRequestWithoutResult() {
        String correlationId = newCorrelationId("dig-ipa-400");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.error(WebClientResponseException.create(
                        400, "Bad Request", HttpHeaders.EMPTY,
                        new byte[0], StandardCharsets.UTF_8)));

        submitAndConsume(correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("ERROR", attribute(request, "status"));
        assertEquals("IPA", attribute(request, "registry"));
        assertEquals("IPA#ERROR", attribute(request, "registryStatus"));
        assertNull(attribute(request, "resultPayload"));
        verifyNoInteractions(infoCamereClient, inadClient);
    }

    /** IPA risposta applicativa con errore: propaga l'errore senza persistere. */
    @Test
    void Ipa_ErrorCodeInResult_IsPropagatedAndNothingIsPersisted() {
        String correlationId = newCorrelationId("dig-ipa-err-code");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.just(ws23ErrorResponse(5, "IPA error")));

        submitAndConsume(correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertEquals("ERROR", attribute(request, "status"));
        assertEquals("IPA", attribute(request, "registry"));
        assertEquals("IPA#ERROR", attribute(request, "registryStatus"));
        assertNull(attribute(request, "resultPayload"));
        verifyNoInteractions(infoCamereClient, inadClient);
    }

    /** IPA errore tecnico: propaga la causa senza persistere. */
    @Test
    void Ipa_TechnicalError_IsPropagatedAndNothingIsPersisted() {
        String correlationId = newCorrelationId("dig-ipa-technical");
        RuntimeException technicalError = new RuntimeException("IPA unavailable");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.error(technicalError));

        postGatewayAddresses("PG", VALID_PG_PIVA, correlationId, DIGITAL, true)
                .expectStatus().isOk();
        PnAddressGatewayEvent.Payload queued = queuedMessage(correlationId);
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> consume(queued));

        assertSame(technicalError, thrown.getCause() != null ? thrown.getCause() : thrown);
        assertTrue(findRequests(correlationId).isEmpty());
        verifyNoInteractions(infoCamereClient, inadClient);
    }

    /** IPA not found: WORKED senza indirizzo e passaggio previsto a IniPEC. */
    @Test
    void Ipa_NotFound_PersistsWorkedRequestWithoutResultAndNextRegistryInipec() {
        String correlationId = newCorrelationId("dig-ipa-not-found");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.just(ipaNotFoundResponse()));

        submitAndConsume(correlationId);

        assertIPAWorkedWithoutAddress(findSingleRequest(correlationId));
        verifyNoInteractions(infoCamereClient, inadClient);

        // TODO POST-IPA: proseguire IN QUESTO test (non creare uno scenario duplicato).

    }

    /** IPA PEC non valida: WORKED senza indirizzo e passaggio previsto a IniPEC. */
    @Test
    void Ipa_InvalidPec_PersistsWorkedRequestWithoutResultAndNextRegistryInipec() {
        String correlationId = newCorrelationId("dig-ipa-invalid-pec");
        when(ipaClient.callEServiceWS23(eq(VALID_PG_PIVA), any()))
                .thenReturn(Mono.just(ipaFoundResponse("invalid-pec")));

        submitAndConsume(correlationId);

        Map<String, AttributeValue> request = findSingleRequest(correlationId);
        assertIPAWorkedWithoutAddress(request);
        assertNotNull(attribute(request, "originalResponse"));
        verifyNoInteractions(infoCamereClient, inadClient);

        // TODO POST-IPA: proseguire IN QUESTO test fino all'esito IniPEC.
    }

    /**
     * Errore HTTP 400 nel submit del nuovo IniPEC: errore definitivo senza retry.
     */
    @Test
    @Disabled()
    void InipecBatch_SubmitHttp400_MarksRequestErrorWithoutRetry() {

    }
    /**
     * Nuovo IniPEC HTTP 500: retryCount 1 -> 2, poi ERROR.
     * Un'esecuzione successiva non reinvia la richiesta.
     */
    @Test
    @Disabled()
    void InipecBatch_SubmitHttp500_RetriesUntilMaxAndStops() {
    }

    /**
     * IPA NotFound -> IniPEC con PEC impresa valida
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_BusinessPecIsReturned() {

    }

    /**
     * IPA NotFound -> IniPEC con PEC impresa e professionali valide.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecBusinessAndAllProfessionalPecsAreReturned() {

    }

    /**
     * IPA NotFound -> IniPEC con solo PEC professionali valide.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_Inipec_AllProfessionalPecsArePreserved() {

    }

    /**
     * IPA NotFound -> IniPEC con PEC impresa invalida e professionale valida.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_Inipec_InvalidBusinessPecKeepsValidProfessionalPec() {

    }

    /**
     * IPA NotFound -> IniPEC ER fino al limite.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecErRetriesThenEndsInErrorAtConfiguredLimit() {

    }

    /**
     * IPA NotFound -> IniPEC polling in progress.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecPollingInProgressSchedulesRetry() {
    }

    /**
     * IPA NotFound -> IniPEC metadata di errore.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecErrorMetadataSchedulesRetry() {

    }

    /**
     * IPA NotFound -> IniPEC con PEC invalida -> INAD sync.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecInvalidPecFallsBackToInadSync() {

    }

    /**
     * IPA NotFound -> IniPEC ND -> INAD sync.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecNdFallsBackToInadSync() {

    }

    /**
     * IPA NotFound -> IniPEC NF -> INAD sync.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecNfFallsBackToInadSync() {
    }

    /**
     * IPA NotFound -> IniPEC senza CF richiesto -> INAD sync.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_InipecMissingTaxIdFallsBackToInadSync() {

    }


    private PnAddressGatewayEvent.Payload queuedMessage(String correlationId) {
        return receiveInputMessage(correlationId)
                .orElseGet(() -> fail("Input queue message not found for " + correlationId));
    }

    private void assertIPAWorkedRequest(Map<String, AttributeValue> request) {
        assertEquals("WORKED", attribute(request, "status"));
        assertEquals("IPA", attribute(request, "registry"));
        assertEquals("IPA#WORKED", attribute(request, "registryStatus"));
        assertEquals("PG", attribute(request, "recipientType"));
        assertEquals(DIGITAL, attribute(request, "domicileType"));
        assertEquals(VALID_PG_PIVA, attribute(request, "taxId"));
        assertEquals(CX_ID, attribute(request, "clientId"));
        assertEquals("INIPEC", attribute(request, "nextRegistry"));
        assertNotNull(request.get("ttl"));
    }

    private void assertIPAWorkedWithoutAddress(Map<String, AttributeValue> request) {
        assertIPAWorkedRequest(request);
        assertNull(attribute(request, "resultPayload"));
    }
}
