package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.utils.MDCUtils;
import it.pagopa.pn.commons.utils.ValidateUtils;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.AddressInternalResult;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_CX_ID_FLAG;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.*;

@Service
@lombok.CustomLog
@RequiredArgsConstructor
public class GatewayService {

    private final SqsService sqsService;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final PhysicalAddressService physicalAddressService;
    private final DigitalAddressService digitalAddressService;
    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesRequestsRepository nationalRegistriesRequestsRepository;
    private final InfoCamereService infoCamereService;
    private final ValidateTaxIdUtils validateTaxIdUtils;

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

    public Mono<AddressOKDto> handleMessage(PnAddressGatewayEvent.Payload payload) {
        AddressRequestBodyDto addressRequestBodyDto = toAddressRequestBodyDto(payload);
        validateTaxIdUtils.validateTaxId(payload.getTaxId(), PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        return retrieveDigitalOrPhysicalAddress(payload.getRecipientType(), payload.getPnNationalRegistriesCxId(), addressRequestBodyDto)
                .contextWrite(ctx -> gatewayUtils.enrichFluxContext(ctx, MDCUtils.retrieveMDCContextMap()));
    }

    public Mono<AddressOKDto> retrieveDigitalOrPhysicalAddress(String recipientType, String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto) {
        log.info("recipientType {} and domicileType {}", recipientType, addressRequestBodyDto.getFilter().getDomicileType());
        RecipientType recipientTypeEnum = RecipientType.fromString(recipientType);
        return switch (recipientTypeEnum) {
            case PF -> retrieveAddressForPF(pnNationalRegistriesCxId, addressRequestBodyDto);
            case PG -> retrieveAddressForPG(pnNationalRegistriesCxId, addressRequestBodyDto);
        };
    }

    private Mono<AddressOKDto> retrieveAddressForPF(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto) {
        String correlationId = addressRequestBodyDto.getFilter().getCorrelationId();
        InternalCodeSqsDto dlqMessage = toInternalCodeSqsDto(addressRequestBodyDto.getFilter(), PF.name(), pnNationalRegistriesCxId);

        Mono<Void> operation = isPhysical(addressRequestBodyDto)
                ? getPhysicalAddressForPF(pnNationalRegistriesCxId, addressRequestBodyDto, correlationId)
                : getDigitalAddressForPF(pnNationalRegistriesCxId, addressRequestBodyDto, correlationId);

        return operation
                .onErrorResume(e -> handleError(e, getOutputMessage(addressRequestBodyDto, correlationId, e), pnNationalRegistriesCxId, dlqMessage))
                .thenReturn(mapToAddressesOKDto(correlationId));
    }

    private Mono<AddressOKDto> retrieveAddressForPG(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto) {
        String correlationId = addressRequestBodyDto.getFilter().getCorrelationId();
        InternalCodeSqsDto dlqMessage = toInternalCodeSqsDto(addressRequestBodyDto.getFilter(), PG.name(), pnNationalRegistriesCxId);

        Mono<Void> operation = isPhysical(addressRequestBodyDto)
                ? getPhysicalAddressForPG(pnNationalRegistriesCxId, addressRequestBodyDto, correlationId)
                : getDigitalAddressForPG(pnNationalRegistriesCxId, addressRequestBodyDto, correlationId);

        return operation
                .onErrorResume(e -> handleError(e, null, pnNationalRegistriesCxId, dlqMessage))
                .thenReturn(mapToAddressesOKDto(correlationId));
    }

    private Mono<Void> getPhysicalAddressForPF(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        return physicalAddressService.retrieveAsyncPhysicalAddressFromAnpr(addressRequestBodyDto, correlationId)
                .flatMap(result -> sqsService.pushToOutputQueue(new GatewayResponse(result.codeSqsDto(), pnNationalRegistriesCxId)))
                .then();
    }

    private Mono<Void> getDigitalAddressForPF(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        if (nationalRegistriesConfig.isEnableInadMassiveApi()) {
            NationalRegistriesRequest nationalRegistriesRequest = constructNationalRegistriesRequest(addressRequestBodyDto, PF, pnNationalRegistriesCxId, GatewayDownstreamService.INAD);
            return inizializeBatchRequest(nationalRegistriesRequest).then();
        }

        return digitalAddressService.retrieveDigitalAddressFromInadSync(addressRequestBodyDto, correlationId, PF)
                .flatMap(result -> {
                    if (result instanceof AddressInternalResult.NotFound && nationalRegistriesConfig.isEnablePfPecFallbackFlow()) {
                        log.info("correlationId: {} - PEC not found on INAD, fallback to INI-PEC", correlationId);
                        return inizializeInipecRequest(pnNationalRegistriesCxId, addressRequestBodyDto, PF);
                    }
                    return sqsService.pushToOutputQueue(new GatewayResponse(result.codeSqsDto(), pnNationalRegistriesCxId)).then();
                });
    }

    private Mono<Void> getPhysicalAddressForPG(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        return physicalAddressService.retrieveAsyncPhysicalAddressFromRegistroImprese(addressRequestBodyDto, correlationId)
                .flatMap(result -> sqsService.pushToOutputQueue(new GatewayResponse(result.codeSqsDto(), pnNationalRegistriesCxId)))
                .then();
    }


    private Mono<Void> getDigitalAddressForPG(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto, String correlationId) {
        return digitalAddressService.retrieveDigitalAddressFromIpa(addressRequestBodyDto, correlationId)
                .flatMap(result -> {
                    if (result instanceof AddressInternalResult.Found(CodeSqsDto codeSqsDto)) {
                        return sqsService.pushToOutputQueue(new GatewayResponse(codeSqsDto, pnNationalRegistriesCxId)).then();
                    }
                    return inizializeInipecRequest(pnNationalRegistriesCxId, addressRequestBodyDto, PG);
                });
    }

    private Mono<Void> inizializeInipecRequest(String pnNationalRegistriesCxId, AddressRequestBodyDto addressRequestBodyDto, RecipientType recipientType) {
        if (nationalRegistriesConfig.isEnableOldInipecFlow()) {
            log.info("Creating request on legacy INIPEC flow for correlationId: {}", addressRequestBodyDto.getFilter().getCorrelationId());
            return infoCamereService.getIniPecDigitalAddress(pnNationalRegistriesCxId, convertToGetDigitalAddressIniPecRequest(addressRequestBodyDto.getFilter().getCorrelationId(), addressRequestBodyDto.getFilter().getTaxId()), addressRequestBodyDto.getFilter().getReferenceRequestDate(), recipientType)
                    .then();
        }
        NationalRegistriesRequest nationalRegistriesRequest = constructNationalRegistriesRequest(addressRequestBodyDto, recipientType, pnNationalRegistriesCxId, GatewayDownstreamService.INIPEC);
        return inizializeBatchRequest(nationalRegistriesRequest).then();
    }

    private CodeSqsDto getOutputMessage(AddressRequestBodyDto addressRequestBodyDto, String correlationId, Throwable error) {
        if (isPhysical(addressRequestBodyDto)) {
            return errorAnprToSqsDto(correlationId, error);
        }
        return nationalRegistriesConfig.isEnablePfPecFallbackFlow() ? null : errorInadToSqsDto(correlationId, error);
    }

    private Mono<Void> handleError(Throwable error, CodeSqsDto outputMessage, String cxId, InternalCodeSqsDto dlqMessage) {
        return outputMessage != null ? sqsService.pushToOutputQueue(new GatewayResponse(outputMessage, cxId)) : handleExceptionAndSendToDlq(error, dlqMessage);
    }

    private boolean isPhysical(AddressRequestBodyDto request) {
        return AddressRequestBodyFilterDto.DomicileTypeEnum.PHYSICAL.equals(request.getFilter().getDomicileType());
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
        return physicalAddressService.retrieveSyncPhysicalAddresses(physicalAddressesRequestBodyDto);
    }

    public Mono<NationalRegistriesRequest> inizializeBatchRequest(NationalRegistriesRequest nationalRegistriesRequest) {
        return nationalRegistriesRequestsRepository.putRequest(nationalRegistriesRequest)
                .doOnNext(batchRequest -> log.info("CreatedRequest for correlationId: {}", nationalRegistriesRequest.getCorrelationId()))
                .doOnError(throwable -> log.info("Failed to create Request for correlationId: {}", nationalRegistriesRequest.getCorrelationId()));
    }
}
