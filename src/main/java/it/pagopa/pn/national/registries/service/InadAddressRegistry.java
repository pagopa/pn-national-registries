package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.inad.InadClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.converter.InadConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@lombok.CustomLog
@RequiredArgsConstructor
public class InadAddressRegistry implements AddressRegistry {

    private final NationalRegistriesRequestsRepository requestsRepository;
    private final InadClient inadClient;
    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesConfig nationalRegistriesConfig;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.INAD;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.DIGITAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        if (nationalRegistriesConfig.isEnableInadMassiveApi()) {
            NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.NOT_WORKED);
            return requestsRepository.putRequest(entity).then();
        }
        return retrieveDigitalAddressFromInadSync(payload, nextRegistry);
    }

    public Mono<Void> retrieveDigitalAddressFromInadSync(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        String correlationId = payload.getCorrelationId();
        RecipientType recipientType = RecipientType.fromString(payload.getRecipientType());
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.WORKED);
        return inadClient.callEService(payload.getTaxId(), correlationId)
                .doOnNext(responseRequestDigitalAddress -> entity.setOriginalResponse(gatewayUtils.convertToString(responseRequestDigitalAddress)))
                .map(responseRequestDigitalAddressDto -> InadConverter.mapToResponseOk(responseRequestDigitalAddressDto, recipientType, payload.getTaxId(), nationalRegistriesConfig.isEnablePfPecFallbackFlow(), correlationId))
                .doOnNext(response -> logCfRequestedMetric(correlationId, GatewayDownstreamService.INAD, 1))
                .map(response -> GatewayConverter.inadToSqsDto(correlationId, response))
                .doOnNext(codeSqsDto -> {
                    if (!CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress())) {
                        log.info("retrieved digital address from INAD for correlationId: {}", correlationId);
                        logCfWithAddressMetric(correlationId, GatewayDownstreamService.INAD, recipientType, DigitalAddressRecipientType.fromValue(codeSqsDto.getDigitalAddress().getFirst().getRecipient()));
                    }
                })
                .onErrorResume(e -> {
                    CodeSqsDto codeSqsDto = GatewayConverter.errorInadToSqsDto(correlationId, e);
                    if (codeSqsDto != null) {
                        log.info("correlationId: {} - INAD - indirizzo non presente", correlationId);
                        logCfRequestedMetric(correlationId, GatewayDownstreamService.INAD, 1);
                        return Mono.just(codeSqsDto);
                    }
                    return Mono.error(e);
                })
                .doOnError(e -> gatewayUtils.logEServiceError(e, "can not retrieve digital address from INAD: {}"))
                .doOnNext(codeSqsDto -> {
                    if (!CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress())
                            || Objects.isNull(nextRegistry)) {
                        entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(
                                new GatewayResponse(codeSqsDto, payload.getPnNationalRegistriesCxId())));
                    }
                })
                .then(Mono.defer(() -> {
                    entity.setTtl(Instant.now()
                            .plusSeconds(nationalRegistriesConfig.getTtl())
                            .getEpochSecond());
                    return requestsRepository.putRequest(entity);
                }))
                .then();
    }
}
