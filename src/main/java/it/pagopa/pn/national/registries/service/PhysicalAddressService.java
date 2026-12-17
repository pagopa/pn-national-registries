package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.log.PnAuditLogEvent;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.AddressInternalResult;
import it.pagopa.pn.national.registries.model.gateway.AddressQueryRequest;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_ANPR_ADDRESS;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@RequiredArgsConstructor
@Component
@CustomLog
public class PhysicalAddressService{

    private static final String AUDIT_LOG_END_SUCCESS_MESSAGE = "The registry {} has responded successfully for the request with correlationId: {} and recIndex: {}";
    private static final String AUDIT_LOG_END_FAILURE_MESSAGE = "The registry {} has responded with an error for the request with correlationId: {} and recIndex: {}";

    private final InfoCamereService infoCamereService;
    private final AnprAddressRegistry anprAddressRegistry;
    private final GatewayUtils gatewayUtils;
    private final ValidateTaxIdUtils validateTaxIdUtils;

    public Mono<PhysicalAddressesResponseDto> retrieveSyncPhysicalAddresses(PhysicalAddressesRequestBodyDto request) {
        log.info("Starting retrievePhysicalAddresses - request: {}", request);
        if (CollectionUtils.isEmpty(request.getAddresses()) || request.getAddresses().stream().anyMatch(Objects::isNull)) {
            return Mono.error(new PnNationalRegistriesException("addresses required and must not contain null elements", HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null, Charset.defaultCharset(), AddressErrorDto.class));
        }

        return Flux.fromIterable(GatewayConverter.toAddressQueryRequests(request))
                .flatMap(this::retrieveSyncPhysicalAddress)
                .collectList()
                .map(addresses -> GatewayConverter.convertToPhysicalAddressesResponseDto(addresses, request.getCorrelationId()));
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddress(AddressQueryRequest addressQueryRequest) {
        validateTaxIdUtils.validateTaxId(addressQueryRequest.getTaxId(), PROCESS_NAME_ANPR_ADDRESS, false);

        return switch (addressQueryRequest.getRecipientType()) {
            case PF -> retrieveSyncPhysicalAddressForPF(addressQueryRequest);
            case PG -> retrieveSyncPhysicalAddressForPG(addressQueryRequest);
        };
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPF(AddressQueryRequest addressQueryRequest) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(addressQueryRequest, GatewayDownstreamService.ANPR);

        return anprAddressRegistry.getAddressANPR(GatewayConverter.convertToGetAddressAnprRequest(addressQueryRequest))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(addressQueryRequest.getCorrelationId(), GatewayDownstreamService.ANPR, 1))
                .map(res -> GatewayConverter.convertAnprResponseToInternalRecipientAddress(res, addressQueryRequest))
                .doOnNext(physicalAddressResponseDto -> {
                    if(Objects.nonNull(physicalAddressResponseDto.getPhysicalAddress())){
                        logCfWithAddressMetric(
                                addressQueryRequest.getCorrelationId(),
                                GatewayDownstreamService.ANPR,
                                RecipientType.PF,
                                null
                        );
                    }
                })
                .onErrorResume(GatewayConverter.isAnprAddressNotFound, e -> {
                    log.info("correlationId: {} recIndex {} - ANPR - indirizzo non presente", addressQueryRequest.getCorrelationId(), addressQueryRequest.getRecIndex());
                    logCfRequestedMetric(addressQueryRequest.getCorrelationId(), GatewayDownstreamService.ANPR, 1);
                    return Mono.just(GatewayConverter.anprNotFoundErrorToPhysicalAddressSQSMessage(addressQueryRequest));
                })
                .doOnNext(res -> auditLogEvent.generateSuccess(AUDIT_LOG_END_SUCCESS_MESSAGE, GatewayDownstreamService.ANPR, addressQueryRequest.getCorrelationId(), addressQueryRequest.getRecIndex()).log())
                .doOnError(e -> auditLogEvent.generateFailure(AUDIT_LOG_END_FAILURE_MESSAGE, GatewayDownstreamService.ANPR, addressQueryRequest.getCorrelationId(), addressQueryRequest.getRecIndex(), e).log())
                .onErrorResume(t -> Mono.just(gatewayUtils.handleException(t, addressQueryRequest, GatewayDownstreamService.ANPR)));
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPG(AddressQueryRequest addressQueryRequest) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(addressQueryRequest, GatewayDownstreamService.REGISTRO_IMPRESE);
        return infoCamereService.getRegistroImpreseLegalAddress(GatewayConverter.convertToGetAddressRegistroImpreseRequest(addressQueryRequest))
                .doOnNext(getAddressRegistroImpreseOKDto -> logCfRequestedMetric(addressQueryRequest.getCorrelationId(), GatewayDownstreamService.REGISTRO_IMPRESE, 1))
                .map(res -> GatewayConverter.convertRegImprResponseToInternalRecipientAddress(res, addressQueryRequest))
                .doOnNext(physicalAddressResponseDto -> {
                    if(Objects.nonNull(physicalAddressResponseDto.getPhysicalAddress())){
                        logCfWithAddressMetric(
                                addressQueryRequest.getCorrelationId(),
                                GatewayDownstreamService.REGISTRO_IMPRESE,
                                RecipientType.PG,
                                null
                        );
                    }
                })
                .doOnNext(res -> auditLogEvent.generateSuccess(AUDIT_LOG_END_SUCCESS_MESSAGE, GatewayDownstreamService.REGISTRO_IMPRESE, addressQueryRequest.getCorrelationId(), addressQueryRequest.getRecIndex()).log())
                .doOnError(e -> auditLogEvent.generateFailure(AUDIT_LOG_END_FAILURE_MESSAGE, GatewayDownstreamService.REGISTRO_IMPRESE, addressQueryRequest.getCorrelationId(), addressQueryRequest.getRecIndex(), e).log())
                .onErrorResume(t -> Mono.just(gatewayUtils.handleException(t, addressQueryRequest, GatewayDownstreamService.REGISTRO_IMPRESE)));
    }

    public Mono<AddressInternalResult> retrieveAsyncPhysicalAddressFromAnpr(AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        return anprAddressRegistry.getAddressANPR(GatewayConverter.convertToGetAddressAnprRequest(addressRequestBodyDto))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1))
                .map(getAddressANPROKDto -> GatewayConverter.anprToSqsDto(correlationId, getAddressANPROKDto))
                .<AddressInternalResult>map(addressSQSMessageDto -> {
                    if(Objects.nonNull(addressSQSMessageDto.getPhysicalAddress())){
                        logCfWithAddressMetric(correlationId, GatewayDownstreamService.ANPR, RecipientType.PF, null);
                        return new AddressInternalResult.Found(addressSQSMessageDto);
                    }
                    return new AddressInternalResult.NotFound(addressSQSMessageDto);
                })
                .doOnError(GatewayConverter.isAnprAddressNotFound, e -> {
                    log.info("correlationId: {} - ANPR - indirizzo non presente", correlationId);
                    logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1);
                })
                .doOnNext(result -> log.info("retrieved physical address from ANPR for correlationId: {}", correlationId))
                .doOnError(e -> gatewayUtils.logEServiceError(e, "can not retrieve physical address from ANPR: {}"));
    }

    public Mono<AddressInternalResult> retrieveAsyncPhysicalAddressFromRegistroImprese(AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        return infoCamereService.getRegistroImpreseLegalAddress(GatewayConverter.convertToGetAddressRegistroImpreseRequest(addressRequestBodyDto))
                .doOnNext(getAddressRegistroImpreseOKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.REGISTRO_IMPRESE, 1))
                .map(registroImpreseResponse -> GatewayConverter.regImpToSqsDto(correlationId, registroImpreseResponse))
                .<AddressInternalResult>map(addressSQSMessageDto -> {
                    if(Objects.nonNull(addressSQSMessageDto.getPhysicalAddress())){
                        logCfWithAddressMetric(correlationId, GatewayDownstreamService.REGISTRO_IMPRESE, RecipientType.PG, null);
                        return new AddressInternalResult.Found(addressSQSMessageDto);
                    }
                    return new AddressInternalResult.NotFound(addressSQSMessageDto);
                })
                .doOnNext(result -> log.info("retrieved physical address from Registro Imprese for correlationId: {}", correlationId))
                .doOnError(e -> gatewayUtils.logEServiceError(e, "can not retrieve physical address from Registro Imprese: {}"));
    }


}
