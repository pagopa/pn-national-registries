package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.InfoCamereConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.IniPecPollingResponse;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.Pec;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnPollingEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.inipec.DigitalAddress;
import it.pagopa.pn.national.registries.model.inipec.InipecEvaluationResult;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import software.amazon.awssdk.core.async.SdkPublisher;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InipecPollingServiceTest {

    private static final String BATCH_ID = "batch-id";
    private static final String POLLING_ID = "polling-id";
    private static final String SEPARATOR = "~";
    private static final String CORRELATION_ID = "correlation-id";
    private static final String REQUEST_CORRELATION_ID = CORRELATION_ID + SEPARATOR + "1";
    private static final String TAX_ID_PG = "12345678901";
    private static final String TAX_ID_PF = "RSSMRA80A01H501U";
    private static final String CLIENT_ID = "client-id";
    private static final String ORIGINAL_RESPONSE = "serialized-pec";
    private static final String NEGATIVE_PAYLOAD = "serialized-negative-response";
    private static final String POSITIVE_PAYLOAD = "serialized-positive-response";
    private static final int MAX_RETRY = 3;
    private static final int REQUEST_RETRY_AFTER = 60;

    @Mock
    private InfoCamereService infoCamereService;
    @Mock
    private NationalRegistriesRequestsRepository requestsRepository;
    @Mock
    private InfoCamereConverter infoCamereConverter;
    @Mock
    private GatewayUtils gatewayUtils;
    @Mock
    private PollingService pollingService;
    @Mock
    private Page<NationalRegistriesRequest> page;

    private InipecPollingService service;

    @BeforeEach
    void setUp() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchPollingMaxRetry(5);
        inipec.setBatchPollingInProgressMaxRetry(24);
        inipec.setBatchRequestPkSeparator(SEPARATOR);
        inipec.setBatchRequestMaxRetry(MAX_RETRY);
        inipec.setRequestRetryAfter(REQUEST_RETRY_AFTER);

        NationalRegistriesConfig config = new NationalRegistriesConfig();
        config.setInipec(inipec);

        service = new InipecPollingService(infoCamereService, requestsRepository, infoCamereConverter, config, gatewayUtils, pollingService);
    }

    // ---- errore nella chiamata di polling ----

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void pollingErrorIsHandledByRetryLogic(boolean inProgress) {
        IllegalStateException error = new IllegalStateException("polling failed");
        when(infoCamereService.callIniPecEService(BATCH_ID, POLLING_ID)).thenReturn(Mono.error(error));
        when(infoCamereConverter.isPollingResponseNotReady(error)).thenReturn(inProgress);
        when(pollingService.incrementAndCheckRetry(BATCH_ID, 1, 2, inProgress, 5, 24, GatewayDownstreamService.INIPEC, error))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.handleMessage(payload(1, 2))).verifyComplete();

        verify(pollingService).incrementAndCheckRetry(BATCH_ID, 1, 2, inProgress, 5, 24, GatewayDownstreamService.INIPEC, error);
        verify(pollingService, never()).markBatchAsWorked(anyString(), any());
        verifyNoRequestCompletion();
        verifyNoInteractions(requestsRepository);
    }

    @Test
    void retryLogicErrorIsPropagated() {
        IllegalStateException error = new IllegalStateException("polling failed");
        IllegalArgumentException retryError = new IllegalArgumentException("retry exhausted");
        when(infoCamereService.callIniPecEService(BATCH_ID, POLLING_ID)).thenReturn(Mono.error(error));
        when(infoCamereConverter.isPollingResponseNotReady(error)).thenReturn(false);
        when(pollingService.incrementAndCheckRetry(anyString(), any(), any(), anyBoolean(), anyInt(), anyInt(), any(), any()))
                .thenReturn(Mono.error(retryError));

        StepVerifier.create(service.handleMessage(payload(0, 0)))
                .expectErrorMatches(e -> e == retryError)
                .verify();
    }

    // ---- polling riuscito ----

    @Test
    void successfulPollingWithoutRequestsMarksBatchAsWorked() {
        mockPollingSuccess(List.of());

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(pollingService).markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC);
        verifyNoRequestCompletion();
    }

    @Test
    void successfulPollingWithNullBatchSizeMarksBatchAsWorked() {
        mockPollingSuccess(List.of());
        PnPollingEvent.Payload payload = payload(0, 0);
        payload.setBatchSize(null);

        StepVerifier.create(service.handleMessage(payload)).verifyComplete();

        verify(pollingService).markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = GatewayDownstreamService.class, names = "INAD")
    void pecFoundIsMarkedAsWorkedWithPositivePayloadEvenWithNextRegistry(GatewayDownstreamService nextRegistry) {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, null);
        request.setNextRegistry(nextRegistry);
        Pec pec = new Pec().pecImpresa("impresa@pec.it");
        DigitalAddress address = new DigitalAddress();
        address.setAddress(pec.getPecImpresa());
        CodeSqsDto result = new CodeSqsDto();
        result.setDigitalAddress(List.of(address));
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request));
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        when(infoCamereService.evaluateInipecStatoImpresa(REQUEST_CORRELATION_ID, TAX_ID_PG, "PG", pec))
                .thenReturn(new InipecEvaluationResult.Found(result));
        when(gatewayUtils.convertToString(pec)).thenReturn(ORIGINAL_RESPONSE);
        when(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(result, CLIENT_ID))).thenReturn(POSITIVE_PAYLOAD);
        when(pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, POSITIVE_PAYLOAD, ORIGINAL_RESPONSE, true))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(pollingService).markRequestAsWorked(same(request), eq(GatewayDownstreamService.INIPEC), isNull(),
                eq(POSITIVE_PAYLOAD), eq(ORIGINAL_RESPONSE), eq(true));
        verify(pollingService).markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC);
        verifyNoDirectFallback();
    }

    // ---- PEC non trovata ----

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void domicileNotFoundWithoutNextRegistryIsMarkedAsWorkedWithNegativePayload(boolean pecPresent) {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, null);
        String originalResponse = mockDomicileNotFound(request, pecPresent);
        CodeSqsDto codeSqsDto = new CodeSqsDto();
        codeSqsDto.setDigitalAddress(List.of());
        when(infoCamereConverter.convertResponsePecToCodeSqsDto(REQUEST_CORRELATION_ID, null)).thenReturn(codeSqsDto);
        when(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(codeSqsDto, CLIENT_ID))).thenReturn(NEGATIVE_PAYLOAD);
        when(pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, NEGATIVE_PAYLOAD, originalResponse, true))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(pollingService).markRequestAsWorked(same(request), eq(GatewayDownstreamService.INIPEC), isNull(),
                eq(NEGATIVE_PAYLOAD), eq(originalResponse), eq(true));
        verifyNoDirectFallback();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void domicileNotFoundWithNextRegistryIsMarkedAsWorkedWithoutPayload(boolean pecPresent) {
        NationalRegistriesRequest request = request("PF", TAX_ID_PF, null);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        String originalResponse = mockDomicileNotFound(request, pecPresent);
        when(pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, null, originalResponse, false))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(pollingService).markRequestAsWorked(same(request), eq(GatewayDownstreamService.INIPEC), isNull(),
                isNull(), eq(originalResponse), eq(false));
        assertEquals(GatewayDownstreamService.INAD, request.getNextRegistry());
        verify(infoCamereConverter, never()).convertResponsePecToCodeSqsDto(any(), any());
        verify(gatewayUtils, never()).convertGatewayResponseToString(any());
        verifyNoDirectFallback();
    }

    // ---- stato impresa "da riprovare" ----

    @Test
    void retryEvaluationBelowMaxResetsRequestForRetry() {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, 1);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Pec pec = new Pec();
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request));
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        when(infoCamereService.evaluateInipecStatoImpresa(REQUEST_CORRELATION_ID, TAX_ID_PG, "PG", pec))
                .thenReturn(new InipecEvaluationResult.Retry());
        when(requestsRepository.resetStatusForRetry(eq(REQUEST_CORRELATION_ID), eq(request.getCreatedAt().toString()), eq(2), any(Instant.class), eq(GatewayDownstreamService.INIPEC)))
                .thenReturn(Mono.just(request));

        Instant before = Instant.now();
        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        ArgumentCaptor<Instant> attemptAfter = ArgumentCaptor.forClass(Instant.class);
        verify(requestsRepository).resetStatusForRetry(eq(REQUEST_CORRELATION_ID), eq(request.getCreatedAt().toString()), eq(2), attemptAfter.capture(), eq(GatewayDownstreamService.INIPEC));
        assertFalse(attemptAfter.getValue().isBefore(before.plusSeconds(REQUEST_RETRY_AFTER)));
        verify(requestsRepository, never()).updateStatusToError(anyString(), anyString(), any(), any());
        verifyNoRequestCompletion();
    }

    @Test
    void retryEvaluationWithoutPreviousRetriesStartsFromOne() {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, null);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Pec pec = new Pec();
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request));
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        when(infoCamereService.evaluateInipecStatoImpresa(REQUEST_CORRELATION_ID, TAX_ID_PG, "PG", pec))
                .thenReturn(new InipecEvaluationResult.Retry());
        when(requestsRepository.resetStatusForRetry(anyString(), anyString(), eq(1), any(Instant.class), eq(GatewayDownstreamService.INIPEC)))
                .thenReturn(Mono.just(request));

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(requestsRepository).resetStatusForRetry(anyString(), anyString(), eq(1), any(Instant.class), eq(GatewayDownstreamService.INIPEC));
        verifyNoRequestCompletion();
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 10})
    void retryEvaluationAtOrAboveMaxMarksRequestAsError(int previousRetries) {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, previousRetries);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Pec pec = new Pec();
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request));
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        when(infoCamereService.evaluateInipecStatoImpresa(REQUEST_CORRELATION_ID, TAX_ID_PG, "PG", pec))
                .thenReturn(new InipecEvaluationResult.Retry());
        when(requestsRepository.updateStatusToError(REQUEST_CORRELATION_ID, request.getCreatedAt().toString(), GatewayDownstreamService.INIPEC, previousRetries + 1))
                .thenReturn(Mono.just(request));

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(requestsRepository).updateStatusToError(REQUEST_CORRELATION_ID, request.getCreatedAt().toString(), GatewayDownstreamService.INIPEC, previousRetries + 1);
        verify(requestsRepository, never()).resetStatusForRetry(anyString(), anyString(), any(), any(), any());
        verifyNoRequestCompletion();
    }

    @Test
    void errorResettingRequestForRetryIsPropagated() {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, 0);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Pec pec = new Pec();
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request), false);
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        when(infoCamereService.evaluateInipecStatoImpresa(anyString(), anyString(), anyString(), any()))
                .thenReturn(new InipecEvaluationResult.Retry());
        when(requestsRepository.resetStatusForRetry(anyString(), anyString(), any(), any(), any()))
                .thenReturn(Mono.error(new IllegalStateException("dynamo down")));

        StepVerifier.create(service.handleMessage(payload(0, 0)))
                .expectError(IllegalStateException.class)
                .verify();
        verify(pollingService, never()).markBatchAsWorked(anyString(), any());
        verifyNoRequestCompletion();
    }

    @Test
    void successfulPollingReplayWithoutWorkingRequestsOnlyClosesBatch() {
        IniPecPollingResponse response = new IniPecPollingResponse();
        when(infoCamereService.callIniPecEService(BATCH_ID, POLLING_ID)).thenReturn(Mono.just(response));
        when(infoCamereConverter.mapPecByTaxId(response)).thenReturn(Map.of());
        when(requestsRepository.getRequestsBatchId(BATCH_ID, RequestStatusEnum.WORKING)).thenReturn(SdkPublisher.adapt(Flux.empty()));
        AtomicBoolean batchCloseSubscribed = new AtomicBoolean(false);
        when(pollingService.markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC)).thenReturn(Mono.defer(() -> {
            batchCloseSubscribed.set(true);
            return Mono.empty();
        }));

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        assertTrue(batchCloseSubscribed.get());
        verify(requestsRepository).getRequestsBatchId(BATCH_ID, RequestStatusEnum.WORKING);
        verifyNoRequestCompletion();
    }

    @Test
    void successfulPollingDoesNotCloseBatchWhenRequestUpdateFails() {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, null);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request), false);
        when(infoCamereConverter.retrievePec(TAX_ID_PG, pecByTaxId)).thenReturn(null);
        IllegalStateException requestError = new IllegalStateException("request update failed");
        when(pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, null, null, false))
                .thenReturn(Mono.error(requestError));

        StepVerifier.create(service.handleMessage(payload(0, 0))).expectErrorMatches(error -> error == requestError).verify();

        verify(pollingService, never()).markBatchAsWorked(anyString(), any());
        verifyNoDirectFallback();
    }

    @Test
    void successfulPollingPropagatesBatchCloseFailureAfterRequestUpdate() {
        NationalRegistriesRequest request = request("PG", TAX_ID_PG, null);
        request.setNextRegistry(GatewayDownstreamService.INAD);
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request), false);
        when(infoCamereConverter.retrievePec(TAX_ID_PG, pecByTaxId)).thenReturn(null);
        IllegalStateException batchError = new IllegalStateException("batch update failed");
        AtomicBoolean requestUpdateSubscribed = new AtomicBoolean(false);
        when(pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, null, null, false))
                .thenReturn(Mono.fromRunnable(() -> requestUpdateSubscribed.set(true)));
        when(pollingService.markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC)).thenAnswer(invocation -> {
            assertTrue(requestUpdateSubscribed.get());
            return Mono.error(batchError);
        });

        StepVerifier.create(service.handleMessage(payload(0, 0))).expectErrorMatches(error -> error == batchError).verify();

        verifyNoDirectFallback();
    }

    // ---- richieste multiple ----

    @Test
    void everyRequestOfTheBatchIsProcessed() {
        NationalRegistriesRequest pf = request("PF", TAX_ID_PF, null);
        pf.setCorrelationId("pf-corr" + SEPARATOR + "1");
        NationalRegistriesRequest pg = request("PG", TAX_ID_PG, null);
        pg.setCorrelationId("pg-corr" + SEPARATOR + "2");
        pg.setNextRegistry(GatewayDownstreamService.INAD);
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(pf, pg));
        when(infoCamereConverter.retrievePec(anyString(), eq(pecByTaxId))).thenReturn(null);
        CodeSqsDto codeSqsDto = new CodeSqsDto();
        when(infoCamereConverter.convertResponsePecToCodeSqsDto(pf.getCorrelationId(), null)).thenReturn(codeSqsDto);
        when(gatewayUtils.convertGatewayResponseToString(any())).thenReturn(NEGATIVE_PAYLOAD);
        when(pollingService.markRequestAsWorked(pf, GatewayDownstreamService.INIPEC, null, NEGATIVE_PAYLOAD, null, true))
                .thenReturn(Mono.empty());
        when(pollingService.markRequestAsWorked(pg, GatewayDownstreamService.INIPEC, null, null, null, false))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.handleMessage(payload(0, 0))).verifyComplete();

        verify(pollingService).markRequestAsWorked(pf, GatewayDownstreamService.INIPEC, null, NEGATIVE_PAYLOAD, null, true);
        verify(pollingService).markRequestAsWorked(pg, GatewayDownstreamService.INIPEC, null, null, null, false);
        verify(pollingService).markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC);
        verifyNoDirectFallback();
    }

    // ---- helper ----

    private String mockDomicileNotFound(NationalRegistriesRequest request, boolean pecPresent) {
        Map<String, Pec> pecByTaxId = mockPollingSuccess(List.of(request));
        Pec pec = pecPresent ? new Pec() : null;
        when(infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId)).thenReturn(pec);
        if (pecPresent) {
            when(infoCamereService.evaluateInipecStatoImpresa(REQUEST_CORRELATION_ID, request.getTaxId(), request.getRecipientType(), pec))
                    .thenReturn(new InipecEvaluationResult.NotFound());
            when(gatewayUtils.convertToString(pec)).thenReturn(ORIGINAL_RESPONSE);
            return ORIGINAL_RESPONSE;
        }
        return null;
    }

    private void verifyNoRequestCompletion() {
        verify(pollingService, never()).markRequestAsWorked(any(), any(), any(), any(), any(), anyBoolean());
        verifyNoDirectFallback();
    }

    private void verifyNoDirectFallback() {
        verify(pollingService, never()).createFallbackRequest(any(), any(), any());
        verify(requestsRepository, never()).completeWithFallback(any(), any());
        verify(requestsRepository, never()).putRequest(any());
    }

    private Map<String, Pec> mockPollingSuccess(List<NationalRegistriesRequest> requests) {
        return mockPollingSuccess(requests, true);
    }

    private Map<String, Pec> mockPollingSuccess(List<NationalRegistriesRequest> requests, boolean closeBatch) {
        IniPecPollingResponse response = new IniPecPollingResponse();
        Map<String, Pec> pecByTaxId = Map.of();
        when(infoCamereService.callIniPecEService(BATCH_ID, POLLING_ID)).thenReturn(Mono.just(response));
        when(infoCamereConverter.mapPecByTaxId(response)).thenReturn(pecByTaxId);
        when(page.items()).thenReturn(requests);
        when(requestsRepository.getRequestsBatchId(BATCH_ID, RequestStatusEnum.WORKING))
                .thenReturn(SdkPublisher.adapt(Flux.just(page)));
        if (closeBatch) {
            when(pollingService.markBatchAsWorked(BATCH_ID, GatewayDownstreamService.INIPEC)).thenReturn(Mono.empty());
        }
        return pecByTaxId;
    }

    private static PnPollingEvent.Payload payload(int errorRetryCount, int inProgressRetryCount) {
        return PnPollingEvent.Payload.builder()
                .registry(GatewayDownstreamService.INIPEC)
                .batchId(BATCH_ID)
                .pollingId(POLLING_ID)
                .batchSize(1)
                .errorRetryCount(errorRetryCount)
                .inProgressRetryCount(inProgressRetryCount)
                .build();
    }

    private static NationalRegistriesRequest request(String recipientType, String taxId, Integer retryCount) {
        NationalRegistriesRequest request = new NationalRegistriesRequest();
        request.setCorrelationId(REQUEST_CORRELATION_ID);
        request.setCreatedAt(Instant.parse("2026-01-01T10:00:00Z"));
        request.setTaxId(taxId);
        request.setRecipientType(recipientType);
        request.setClientId(CLIENT_ID);
        request.setRetryCount(retryCount);
        return request;
    }

}
