package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class RegistroImpreseAddressRegistry implements AddressRegistry {

    private final InfoCamereClient infoCamereClient;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final GatewayUtils gatewayUtils;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.REGISTRO_IMPRESE;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.PHYSICAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, WORKED, nationalRegistriesConfig.getBatchRequestTtl());
        return retrieveAddress(payload.getTaxId(), payload.getCorrelationId(), entity)
                .onErrorResume(error -> error instanceof WebClientResponseException exception
                                && exception.getStatusCode().value() == HttpStatus.BAD_REQUEST.value(),
                        error -> Mono.just(constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.ERROR, nationalRegistriesConfig.getBatchRequestTtl())))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    Mono<NationalRegistriesRequest> retrieveAddress(String taxId, String correlationId, NationalRegistriesRequest entity) {
        return infoCamereClient.getLegalAddress(taxId)
                .doOnError(throwable -> log.info("Failed to get Legal Address"))
                .doOnNext(response -> entity.setOriginalResponse(gatewayUtils.convertToString(response)))
                .doOnNext(response -> logCfRequestedMetric(correlationId, registry(), 1))
                .map(response -> GatewayConverter.regImpToSqsDto(correlationId, response))
                .doOnNext(codeSqsDto -> {
                    boolean hasAddress = Objects.nonNull(codeSqsDto.getPhysicalAddress());
                    if (hasAddress) {
                        logCfWithAddressMetric(correlationId, registry(), RecipientType.PG, null);
                    }
                    if (hasAddress || Objects.isNull(entity.getNextRegistry())) {
                        entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(codeSqsDto, correlationId)));
                    }
                })
                .doOnNext(result -> log.info("Retrieved physical address from Registro Imprese for correlationId: {}", correlationId))
                .doOnError(e -> gatewayUtils.logEServiceError(e, "Can not retrieve physical address from Registro Imprese: {}"))
                .thenReturn(entity);
    }
}