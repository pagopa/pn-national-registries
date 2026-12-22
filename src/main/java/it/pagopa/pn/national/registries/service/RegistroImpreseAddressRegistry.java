package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.converter.InfoCamereConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressRegistroImpreseRequestBodyDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.AddressInternalResult;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.AddressQueryRequest;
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

import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.ERROR;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesExceptionCodes.ODE_REGISTRO_IMPRESE;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class RegistroImpreseAddressRegistry implements AddressRegistry {

    private final InfoCamereClient infoCamereClient;
    private final InfoCamereConverter infoCamereConverter;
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
    public Mono<Void> submit(PnAddressGatewayEvent.Payload request, GatewayDownstreamService nextRegistry) {
        return retrieveAddress(request.getTaxId(), request.getCorrelationId())
                .map(result -> {
                    NationalRegistriesRequest entity = constructNationalRegistriesRequest(
                            request, registry(), null, WORKED, nationalRegistriesConfig.getBatchRequestTtl());
                    entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(
                            new GatewayResponse(result.codeSqsDto(), request.getPnNationalRegistriesCxId())));
                    return entity;
                })
                .onErrorResume(WebClientResponseException.class, error ->
                        HttpStatus.BAD_REQUEST.equals(error.getStatusCode())
                                ? Mono.fromSupplier(() -> constructNationalRegistriesRequest(
                                request, registry(), nextRegistry, ERROR,
                                nationalRegistriesConfig.getBatchRequestTtl()))
                                : Mono.error(error))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    Mono<AddressInternalResult> retrieveAddress(String taxId, String correlationId) {
        AddressQueryRequest query = AddressQueryRequest.builder()
                .taxId(taxId).correlationId(correlationId).build();
        GetAddressRegistroImpreseRequestBodyDto registryRequest =
                GatewayConverter.convertToGetAddressRegistroImpreseRequest(query);

        return infoCamereClient.getLegalAddress(taxId)
                .switchIfEmpty(Mono.error(() -> new PnInternalException(
                        "Empty response from Registro Imprese", ODE_REGISTRO_IMPRESE)))
                .map(response -> infoCamereConverter.checkIfResponseIsInfoCamereError(response)
                        ? infoCamereConverter.mapToResponseOkByRequest(registryRequest)
                        : infoCamereConverter.mapToResponseOkByResponse(response))
                .doOnNext(response -> logCfRequestedMetric(correlationId, registry(), 1))
                .map(response -> GatewayConverter.regImpToSqsDto(correlationId, response))
                .<AddressInternalResult>map(address -> {
                    if (Objects.isNull(address.getPhysicalAddress())) {
                        return new AddressInternalResult.NotFound(address);
                    }
                    logCfWithAddressMetric(correlationId, registry(), RecipientType.PG, null);
                    return new AddressInternalResult.Found(address);
                })
                .doOnNext(result -> log.info("Retrieved physical address from Registro Imprese for correlationId: {}", correlationId))
                .doOnError(e -> gatewayUtils.logEServiceError(e, "Can not retrieve physical address from Registro Imprese: {}"));
    }
}