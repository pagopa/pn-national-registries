package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_CX_ID_FLAG;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_ANPR_ADDRESS;

@Service
@lombok.CustomLog
@RequiredArgsConstructor
public class GatewayService {

    private final SqsService sqsService;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final PhysicalAddressService physicalAddressService;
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
                .thenReturn(new AddressOKDto().correlationId(correlationId));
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

    private Mono<PhysicalAddressesResponseDto> retrievePhysicalAddresses(PhysicalAddressesRequestBodyDto request) {
        log.info("Starting retrievePhysicalAddresses - request: {}", request);
        if (CollectionUtils.isEmpty(request.getAddresses()) || request.getAddresses().stream().anyMatch(Objects::isNull)) {
            return Mono.error(new PnNationalRegistriesException("addresses required and must not contain null elements", HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null, Charset.defaultCharset(), AddressErrorDto.class));
        }
        return Flux.fromIterable(request.getAddresses())
                .doOnNext(address -> validateTaxIdUtils.validateTaxId(address.getTaxId(), PROCESS_NAME_ANPR_ADDRESS, false))
                .flatMap(address -> physicalAddressService.retrieveSyncPhysicalAddress(address, request.getCorrelationId(), request.getReferenceRequestDate()))
                .collectList()
                .map(addresses -> GatewayConverter.convertToPhysicalAddressesResponseDto(addresses, request.getCorrelationId()));
    }
}
