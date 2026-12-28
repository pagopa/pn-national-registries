package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.log.PnAuditLogEvent;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.GatewayError;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;
import java.util.Date;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_CX_ID_FLAG;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_ANPR_ADDRESS;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequestForSyncRequest;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@lombok.CustomLog
@RequiredArgsConstructor
public class GatewayService {

    private static final String AUDIT_LOG_END_SUCCESS_MESSAGE = "The registry {} has responded successfully for the request with correlationId: {} and recIndex: {}";
    private static final String AUDIT_LOG_END_FAILURE_MESSAGE = "The registry {} has responded with an error for the request with correlationId: {} and recIndex: {}";

    private final SqsService sqsService;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesRequestsRepository nationalRegistriesRequestsRepository;
    private final ValidateTaxIdUtils validateTaxIdUtils;
    private final AnprAddressRegistry anprAddressRegistry;
    private final RegistroImpreseAddressRegistry registroImpreseAddressRegistry;

    public Mono<AddressOKDto> retrieveDigitalOrPhysicalAddressAsync(String recipientType, String pnNationalRegistriesCxId, AddressRequestBodyDto request) {
        checkFlagPnNationalRegistriesCxId(pnNationalRegistriesCxId);
        String correlationId = request.getFilter().getCorrelationId();

        return sqsService.pushToInputQueue(InternalCodeSqsDto.builder()
                        .taxId(request.getFilter().getTaxId())
                        .correlationId(request.getFilter().getCorrelationId())
                        .recipientType(recipientType)
                        .domicileType(request.getFilter().getDomicileType().getValue())
                        .referenceRequestDate(request.getFilter().getReferenceRequestDate())
                        .pnNationalRegistriesCxId(pnNationalRegistriesCxId)
                        .build())
                .thenReturn(mapToAddressesOKDto(correlationId));
    }

    private void checkFlagPnNationalRegistriesCxId(String pnNationalRegistriesCxId) {
        log.logChecking(PROCESS_CHECKING_CX_ID_FLAG);
        if (nationalRegistriesConfig.isEnableCxIdValidation() && pnNationalRegistriesCxId == null) {
            log.logCheckingOutcome(PROCESS_CHECKING_CX_ID_FLAG, false, "pnNationalRegistriesCxId required");
            throw new PnNationalRegistriesException("pnNationalRegistriesCxId required", HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null, Charset.defaultCharset(), AddressErrorDto.class);
        }
        log.logCheckingOutcome(PROCESS_CHECKING_CX_ID_FLAG, true);
    }

    public Mono<Void> handleExceptionAndSendToDlq(Throwable throwable, InternalCodeSqsDto internalCodeSqsDto) {
        if (isDlqEligible(throwable)) {
            return sqsService.pushToInputDlqQueue(internalCodeSqsDto);
        }
        return Mono.error(throwable);
    }

    private boolean isDlqEligible(Throwable throwable) {
        return throwable instanceof PnNationalRegistriesException exception && (exception.getStatusCode() == HttpStatus.BAD_REQUEST
                || exception.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS);
    }

    public Mono<PhysicalAddressesResponseDto> retrieveSyncPhysicalAddresses(PhysicalAddressesRequestBodyDto physicalAddressesRequestBodyDto) {
        return retrievePhysicalAddresses(physicalAddressesRequestBodyDto);
    }

    public Mono<PhysicalAddressesResponseDto> retrievePhysicalAddresses(PhysicalAddressesRequestBodyDto request) {
        log.info("Starting retrievePhysicalAddresses - request: {}", request);
        if (CollectionUtils.isEmpty(request.getAddresses()) || request.getAddresses().stream().anyMatch(Objects::isNull)) {
            return Mono.error(new PnNationalRegistriesException("addresses required and must not contain null elements", HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null, Charset.defaultCharset(), AddressErrorDto.class));
        }
        return Flux.fromIterable(request.getAddresses())
                .flatMap(address -> retrieveSyncPhysicalAddress(address, request.getCorrelationId(), request.getReferenceRequestDate()))
                .collectList()
                .map(addresses -> GatewayConverter.convertToPhysicalAddressesResponseDto(addresses, request.getCorrelationId()));
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddress(RecipientAddressRequestBodyDto requestAddress, String correlationId, Date referenceRequestDate) {
        validateTaxIdUtils.validateTaxId(requestAddress.getTaxId(), PROCESS_NAME_ANPR_ADDRESS, false);
        return switch (requestAddress.getRecipientType()) {
            case PF -> retrieveSyncPhysicalAddressForPF(requestAddress.getTaxId(), requestAddress.getRecIndex(), correlationId, referenceRequestDate);
            case PG -> retrieveSyncPhysicalAddressForPG(requestAddress.getTaxId(), requestAddress.getRecIndex(), correlationId, referenceRequestDate);
        };
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPF(String taxId, Integer recIndex, String correlationId, Date referenceRequestDate) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(recIndex, correlationId, GatewayDownstreamService.ANPR);
        NationalRegistriesRequest entity = constructNationalRegistriesRequestForSyncRequest(
                correlationId,
                taxId,
                referenceRequestDate,
                GatewayDownstreamService.ANPR,
                PHYSICAL,
                PF,
                RequestStatusEnum.WORKED,
                nationalRegistriesConfig.getBatchRequestTtl());

        return anprAddressRegistry.retrieveAddress(taxId, correlationId, referenceRequestDate, entity)
                .flatMap(res -> nationalRegistriesRequestsRepository.putRequest(entity).thenReturn(res))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1))
                .map(res -> AnprAddressRegistry.convertAnprResponseToInternalRecipientAddress(res, correlationId, recIndex))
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
                    return Mono.just(AnprAddressRegistry.anprNotFoundErrorToPhysicalAddressSQSMessage(recIndex));
                })
                .doOnNext(res -> auditLogEvent.generateSuccess(AUDIT_LOG_END_SUCCESS_MESSAGE, GatewayDownstreamService.ANPR, correlationId, recIndex).log())
                .doOnError(e -> auditLogEvent.generateFailure(AUDIT_LOG_END_FAILURE_MESSAGE, GatewayDownstreamService.ANPR, correlationId, recIndex, e).log())
                .onErrorResume(t -> Mono.just(handleException(t, recIndex, GatewayDownstreamService.ANPR)));
    }

    private Mono<PhysicalAddressResponseDto> retrieveSyncPhysicalAddressForPG(String taxId, Integer recIndex, String correlationId, Date referenceRequestDate) {
        PnAuditLogEvent auditLogEvent = gatewayUtils.buildAndPrintRequestAuditLog(recIndex, correlationId, GatewayDownstreamService.REGISTRO_IMPRESE);
        NationalRegistriesRequest entity = constructNationalRegistriesRequestForSyncRequest(
                correlationId,
                taxId,
                referenceRequestDate,
                GatewayDownstreamService.REGISTRO_IMPRESE,
                PHYSICAL,
                PF,
                RequestStatusEnum.WORKED,
                nationalRegistriesConfig.getBatchRequestTtl());

        return registroImpreseAddressRegistry.retrieveAddress(taxId, entity)
                .flatMap(res -> nationalRegistriesRequestsRepository.putRequest(entity).thenReturn(res))
                .doOnNext(getAddressRegistroImpreseOKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.REGISTRO_IMPRESE, 1))
                .map(res -> RegistroImpreseAddressRegistry.convertRegImprResponseToInternalRecipientAddress(res, correlationId, recIndex))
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

    public static AddressOKDto mapToAddressesOKDto(String correlationId) {
        AddressOKDto dto = new AddressOKDto();
        dto.setCorrelationId(correlationId);
        return dto;
    }
}
