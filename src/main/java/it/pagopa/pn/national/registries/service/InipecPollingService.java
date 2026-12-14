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
import it.pagopa.pn.national.registries.model.inipec.InipecEvaluationResult;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static it.pagopa.pn.national.registries.utils.GatewayUtils.retrieveRecipientType;
import static it.pagopa.pn.national.registries.utils.MetricUtils.*;

@Component
@Slf4j
@RequiredArgsConstructor
public class InipecPollingService {

    private final InfoCamereService infoCamereService;
    private final NationalRegistriesRequestsRepository nationalRegistriesRequestsRepository;
    private final InfoCamereConverter infoCamereConverter;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final GatewayUtils gatewayUtils;
    private final PollingService pollingService;

    public Mono<Void> handleMessage(PnPollingEvent.Payload payload) {
        return infoCamereService.callIniPecEService(payload.getBatchId(), payload.getPollingId())
                .onErrorResume(e -> incrementAndCheckRetry(payload.getBatchId(), payload.getErrorRetryCount(), payload.getInProgressRetryCount(), e)
                        .then(Mono.empty()))
                .flatMap(response -> handleSuccessfulPolling(payload.getBatchId(), payload.getBatchSize(), response));
    }

    private Mono<Void> incrementAndCheckRetry(String batchId, Integer retryCount, Integer inProgressRetryCount, Throwable throwable) {
        boolean isInProgressRetry = infoCamereConverter.isPollingResponseNotReady(throwable);
        var iniPecConfig = nationalRegistriesConfig.getInipec();
        return pollingService.incrementAndCheckRetry(batchId, retryCount, inProgressRetryCount, isInProgressRetry, iniPecConfig.getBatchPollingMaxRetry(), iniPecConfig.getBatchPollingInProgressMaxRetry(), GatewayDownstreamService.INIPEC, throwable);
    }

    private Mono<Void> handleSuccessfulPolling(String batchId, Integer batchSize, IniPecPollingResponse response) {
        logBatchCfRequestedMetric(batchId, GatewayDownstreamService.INIPEC, batchSize);
        Map<String, Pec> pecByTaxId = infoCamereConverter.mapPecByTaxId(response);
        return Flux.from(nationalRegistriesRequestsRepository.getRequestsBatchId(batchId, RequestStatusEnum.WORKING))
                .flatMapIterable(Page::items)
                .flatMap(request -> processSuccessfulRequest(request, pecByTaxId))
                .then(Mono.defer(() -> pollingService.markBatchAsWorked(batchId, GatewayDownstreamService.INIPEC)));
    }

    private Mono<Void> processSuccessfulRequest(NationalRegistriesRequest request, Map<String, Pec> pecByTaxId) {
        Pec pec = infoCamereConverter.retrievePec(request.getTaxId(), pecByTaxId);
        if (Objects.isNull(pec)) {
            return handlePecNotFoundResponse(request, request.getOriginalResponse());
        }
        return evaluateStatoImpresa(request, pec);
    }

    private Mono<Void> evaluateStatoImpresa(NationalRegistriesRequest request, Pec pec) {
        InipecEvaluationResult result = infoCamereService.evaluateInipecStatoImpresa(request.getCorrelationId(), request.getTaxId(), request.getRecipientType(), pec);
        String originalResponse = gatewayUtils.convertToString(pec);
        request.setOriginalResponse(originalResponse);
        return switch (result) {
            case InipecEvaluationResult.Found found -> completeWithResult(request, found.codeSqsDto(), originalResponse);
            case InipecEvaluationResult.NotFound ignored -> handlePecNotFoundResponse(request, originalResponse);
            case InipecEvaluationResult.Retry ignored -> handleERState(request);
        };
    }

    private Mono<Void> handlePecNotFoundResponse(NationalRegistriesRequest request, String originalResponse) {
        if (!Objects.isNull(request.getNextRegistry())) {
            return pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, null, originalResponse, false);
        }
        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(request.getCorrelationId(), null);
        return completeWithResult(request, codeSqsDto, originalResponse);
    }

    private Mono<Void> completeWithResult(NationalRegistriesRequest request, CodeSqsDto codeSqsDto, String originalResponse) {
        GatewayResponse gatewayResponse = new GatewayResponse(codeSqsDto, request.getClientId());
        String resultPayload = gatewayUtils.convertGatewayResponseToString(gatewayResponse);
        return pollingService.markRequestAsWorked(request, GatewayDownstreamService.INIPEC, null, resultPayload, originalResponse, true);
    }

    private Mono<Void> handleERState(NationalRegistriesRequest request) {
        logCfWithErrorMetric(request.getCorrelationId(), GatewayDownstreamService.INIPEC, retrieveRecipientType(request.getTaxId(), request.getRecipientType()));
        int retry = Optional.ofNullable(request.getRetryCount()).orElse(0) + 1;
        int maxRetry = nationalRegistriesConfig.getInipec().getBatchRequestMaxRetry();
        if (retry >= maxRetry) {
            log.warn("IniPEC - correlationId {} - max retry reached ({}/{})", request.getCorrelationId(), retry, maxRetry);
            return nationalRegistriesRequestsRepository.updateStatusToError(request.getCorrelationId(), request.getCreatedAt().toString(), GatewayDownstreamService.INIPEC, retry).then();
        }
        Instant attemptAfter = Instant.now().plusSeconds(nationalRegistriesConfig.getInipec().getRequestRetryAfter());
        return nationalRegistriesRequestsRepository.resetStatusForRetry(request.getCorrelationId(), request.getCreatedAt().toString(), retry, attemptAfter, GatewayDownstreamService.INIPEC)
                .doOnSuccess(r -> log.debug("IniPEC - correlationId {} - reset for retry ({}/{})", request.getCorrelationId(), retry, maxRetry))
                .doOnError(e -> log.warn("IniPEC - correlationId {} - failed to reset for retry", request.getCorrelationId(), e))
                .then();
    }


}
