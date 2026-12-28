package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.ipa.IpaClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType;
import it.pagopa.pn.national.registries.constant.DigitalAddressType;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.IpaConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.ResultDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS05ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS23ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.IPAPecDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.IPAPecErrorDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.inipec.DigitalAddress;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_ERROR_IPA;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_ITEMS_IPA;
import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.AddressRegistryUtils.handleRegistryError;
import static it.pagopa.pn.national.registries.utils.DigitalAddressUtils.isValidEmail;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class IpaAddressRegistry implements AddressRegistry {

    private final IpaClient ipaClient;
    private final IpaConverter ipaConverter;
    private final PnNationalRegistriesSecretService pnNationalRegistriesSecretService;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final AddressRegistryUtils addressRegistryUtils;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.IPA;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.DIGITAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.WORKED, nationalRegistriesConfig.getBatchRequestTtl());
        return processAddress(payload.getTaxId(), payload.getCorrelationId(), entity)
                .onErrorResume(error -> handleRegistryError(error, payload, registry(), nextRegistry, nationalRegistriesConfig.getBatchRequestTtl()))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    private Mono<NationalRegistriesRequest> processAddress(String taxId, String correlationId, NationalRegistriesRequest entity) {
        return retrieveAddress(taxId, entity)
                .doOnNext(response -> logCfRequestedMetric(correlationId, registry(), 1))
                .map(response -> addressRegistryUtils.toCodeSqsDto(
                        correlationId,
                        registry(),
                        addressType(),
                        null,
                        convertIpaPecToDigitalAddress(response)))
                .doOnNext(codeSqsDto -> addressRegistryUtils.processGatewayResponse(correlationId, entity, PG, codeSqsDto))
                .doOnError(e -> addressRegistryUtils.logEServiceError(e, "can not retrieve digital address from IPA: {}"))
                .thenReturn(entity);
    }

    public Mono<IPAPecDto> retrieveAddress(String taxId, NationalRegistriesRequest entity) {
        String authId = pnNationalRegistriesSecretService.getIpaSecret(nationalRegistriesConfig.getIpa().getSecret()).getAuthId();
        return callWS23(taxId, authId)
                .flatMap(ws23ResponseDto -> {
                    if (ws23ResponseDto.getResult() != null &&
                            ws23ResponseDto.getResult().getNumItems() != null &&
                            ws23ResponseDto.getResult().getNumItems() > 1 &&
                            ws23ResponseDto.getData() != null &&
                            !ws23ResponseDto.getData().isEmpty()) {
                        String codAmm = ws23ResponseDto.getData().getFirst().getCodAmm();
                        return callWS05(codAmm, authId).map(ipaConverter::convertToIPAPecDtoFromWS05)
                                .doOnNext(response -> {
                                    if (Objects.nonNull(entity)) {
                                        entity.setOriginalResponse(addressRegistryUtils.convertToString(ws23ResponseDto));
                                    }
                                });
                    } else {
                        if (Objects.nonNull(entity)) {
                            entity.setOriginalResponse(addressRegistryUtils.convertToString(ws23ResponseDto));
                        }
                        return Mono.just(ipaConverter.convertToIpaPecDtoFromWS23(ws23ResponseDto));
                    }
                })
                .onErrorResume(this::isResponseDataEmpty, error -> Mono.fromSupplier(IPAPecDto::new));
    }

    private static List<DigitalAddress> convertIpaPecToDigitalAddress(IPAPecDto ipaResponse) {
        if(Objects.nonNull(ipaResponse) && isValidEmail(ipaResponse.getDomicilioDigitale())) {
            DigitalAddress digitalAddress = new DigitalAddress();
            digitalAddress.setAddress(ipaResponse.getDomicilioDigitale());
            digitalAddress.setRecipient(DigitalAddressRecipientType.IMPRESA.getValue());
            digitalAddress.setType(DigitalAddressType.PEC.getValue());
            return List.of(digitalAddress);
        }
        return Collections.emptyList();
    }

    private boolean isResponseDataEmpty(Throwable error) {
        return error instanceof PnNationalRegistriesException exception
                && exception.getStatusCode() == HttpStatus.NOT_FOUND
                && ("Service WS23 responded with 0 items - IPA PEC not found".equalsIgnoreCase(exception.getMessage())
                || "Service WS05 responded with 0 items - IPA PEC not found".equalsIgnoreCase(exception.getMessage()));
    }

    private Mono<WS23ResponseDto> callWS23(String cf, String authId) {
        return ipaClient.callEServiceWS23(cf, authId)
                .doOnNext(ws23ResponseDto -> log.info("Got WS23Response"))
                .doOnError(throwable -> log.info("Failed to callWS23"))
                .map(ws23ResponseDto -> {
                    if (ws23ResponseDto != null) {
                        checkErrorWsResultDto(ws23ResponseDto.getResult());
                        checkNumItemsResultDto(ws23ResponseDto.getResult(), "WS23");
                    }
                    return ws23ResponseDto;
                });
    }

    private Mono<WS05ResponseDto> callWS05(String codAmm, String authId) {
        return ipaClient.callEServiceWS05(codAmm, authId)
                .doOnNext(ws05ResponseDto -> log.info("Got WS05Response for codAmm: {}", codAmm))
                .doOnError(throwable -> log.info("Failed to callWS05 for codAmm: {}", codAmm))
                .map(ws05ResponseDto -> {
                    checkErrorWsResultDto(ws05ResponseDto.getResult());
                    checkNumItemsResultDto(ws05ResponseDto.getResult(), "WS05");
                    return ws05ResponseDto;
                });
    }

    private void checkErrorWsResultDto(ResultDto resultDto) {
        log.logChecking(PROCESS_CHECKING_ERROR_IPA);
        if (resultDto != null && resultDto.getCodErr() != null && resultDto.getCodErr() != 0) {
            log.logCheckingOutcome(PROCESS_CHECKING_ERROR_IPA, false, resultDto.getDescErr());
            throw new PnNationalRegistriesException(resultDto.getDescErr(), HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null,
                    Charset.defaultCharset(), IPAPecErrorDto.class);
        }
        log.logCheckingOutcome(PROCESS_CHECKING_ERROR_IPA, true);
    }

    private void checkNumItemsResultDto(ResultDto resultDto, String service) {
        log.logChecking(PROCESS_CHECKING_ITEMS_IPA);
        if (resultDto != null && resultDto.getNumItems() != null && resultDto.getNumItems() == 0) {
            log.logCheckingOutcome(PROCESS_CHECKING_ITEMS_IPA, false, resultDto.getDescErr());
            throw new PnNationalRegistriesException("Service " + service + " responded with 0 items - IPA PEC not found", HttpStatus.NOT_FOUND.value(),
                    HttpStatus.NOT_FOUND.getReasonPhrase(), null, null,
                    Charset.defaultCharset(), IPAPecErrorDto.class);
        }
        log.logCheckingOutcome(PROCESS_CHECKING_ITEMS_IPA, true);
    }

}
