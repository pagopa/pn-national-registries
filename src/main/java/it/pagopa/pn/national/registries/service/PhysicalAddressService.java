package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.log.PnAuditLogEvent;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.GatewayError;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.RecipientAddressRequestBodyDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Date;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.converter.RegistroImpreseConverter.convertRegImprResponseToInternalRecipientAddress;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@RequiredArgsConstructor
@Component
@CustomLog
public class PhysicalAddressService{

    private static final String AUDIT_LOG_END_SUCCESS_MESSAGE = "The registry {} has responded successfully for the request with correlationId: {} and recIndex: {}";
    private static final String AUDIT_LOG_END_FAILURE_MESSAGE = "The registry {} has responded with an error for the request with correlationId: {} and recIndex: {}";

    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final AnprAddressRegistry anprAddressRegistry;
    private final RegistroImpreseAddressRegistry registroImpreseAddressRegistry;
    private final NationalRegistriesConfig nationalRegistriesConfig;

    public Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddress(RecipientAddressRequestBodyDto requestAddress, String correlationId, Date referenceRequestDate) {
        return switch (requestAddress.getRecipientType()) {
            case PF -> retrieveSyncPhysicalAddressForPF(requestAddress.getTaxId(), requestAddress.getRecIndex(), correlationId, referenceRequestDate);
            case PG -> retrieveSyncPhysicalAddressForPG(requestAddress.getTaxId(), requestAddress.getRecIndex(), correlationId, referenceRequestDate);
        };
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPF(String taxId, Integer recIndex, String correlationId, Date referenceRequestDate) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(recIndex, correlationId, GatewayDownstreamService.ANPR);
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(
                correlationId,
                taxId,
                referenceRequestDate,
                GatewayDownstreamService.ANPR,
                PHYSICAL,
                RequestStatusEnum.WORKED,
                nationalRegistriesConfig.getBatchRequestTtl());

        return anprAddressRegistry.retrieveAddress(taxId, correlationId, referenceRequestDate, entity)
                .flatMap(res -> requestsRepository.putRequest(entity).thenReturn(res))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1))
                .map(res -> anprAddressRegistry.convertAnprResponseToInternalRecipientAddress(res, correlationId, recIndex))
                .doOnNext(physicalAddressResponseDto -> {
                    if(Objects.nonNull(physicalAddressResponseDto.getPhysicalAddress())){
                        logCfWithAddressMetric(
                                correlationId,
                                GatewayDownstreamService.ANPR,
                                PF,
                                null
                        );
                    }
                })
                .onErrorResume(anprAddressRegistry::isAnprAddressNotFound, e -> {
                    log.info("correlationId: {} recIndex {} - ANPR - indirizzo non presente", correlationId, recIndex);
                    logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1);
                    return Mono.just(anprAddressRegistry.convertAnprResponseToInternalRecipientAddress(null, correlationId, recIndex));
                })
                .doOnNext(res -> auditLogEvent.generateSuccess(AUDIT_LOG_END_SUCCESS_MESSAGE, GatewayDownstreamService.ANPR, correlationId, recIndex).log())
                .doOnError(e -> auditLogEvent.generateFailure(AUDIT_LOG_END_FAILURE_MESSAGE, GatewayDownstreamService.ANPR, correlationId, recIndex, e).log())
                .onErrorResume(t -> Mono.just(handleException(t, recIndex, GatewayDownstreamService.ANPR)));
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPG(String taxId, Integer recIndex, String correlationId, Date referenceRequestDate) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(recIndex, correlationId, GatewayDownstreamService.REGISTRO_IMPRESE);
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(
                correlationId,
                taxId,
                referenceRequestDate,
                GatewayDownstreamService.REGISTRO_IMPRESE,
                PHYSICAL,
                RequestStatusEnum.WORKED,
                nationalRegistriesConfig.getBatchRequestTtl());

        return registroImpreseAddressRegistry.retrieveAddress(taxId, entity)
                .flatMap(res -> requestsRepository.putRequest(entity).thenReturn(res))
                .doOnNext(getAddressRegistroImpreseOKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.REGISTRO_IMPRESE, 1))
                .map(res -> convertRegImprResponseToInternalRecipientAddress(res, correlationId, recIndex))
                .doOnNext(physicalAddressResponseDto -> {
                    if(Objects.nonNull(physicalAddressResponseDto.getPhysicalAddress())){
                        logCfWithAddressMetric(
                                correlationId,
                                GatewayDownstreamService.REGISTRO_IMPRESE,
                                RecipientType.PG,
                                null
                        );
                    }
                })
                .doOnNext(res -> auditLogEvent.generateSuccess(AUDIT_LOG_END_SUCCESS_MESSAGE, GatewayDownstreamService.REGISTRO_IMPRESE, correlationId, recIndex).log())
                .doOnError(e -> auditLogEvent.generateFailure(AUDIT_LOG_END_FAILURE_MESSAGE, GatewayDownstreamService.REGISTRO_IMPRESE, correlationId, recIndex, e).log())
                .onErrorResume(t -> Mono.just(handleException(t, recIndex, GatewayDownstreamService.REGISTRO_IMPRESE)));
    }

    public PhysicalAddressResponseDto handleException(Throwable throwable, Integer recIndex, GatewayDownstreamService gatewayDownstreamService) {
        PhysicalAddressResponseDto addressInfo = new PhysicalAddressResponseDto();
        addressInfo.setRecIndex(recIndex);
        addressInfo.setRegistry(gatewayDownstreamService.name());
        addressInfo.setError(toAddressResponseError(throwable).name());
        addressInfo.setErrorStatus(toAddressResponseErrorStatus(throwable).value());
        return addressInfo;
    }


    private GatewayError toAddressResponseError(Throwable throwable) {
        if(throwable instanceof PnNationalRegistriesException exception && exception.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
            return GatewayError.DOWNSTREAM_TOO_MANY_REQUESTS;
        }
        return GatewayError.DOWNSTREAM_REQUEST_ERROR;
    }

    private HttpStatus toAddressResponseErrorStatus(Throwable throwable) {
        if(throwable instanceof PnNationalRegistriesException exception) {
            return HttpStatus.valueOf(exception.getStatusCode().value());
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
