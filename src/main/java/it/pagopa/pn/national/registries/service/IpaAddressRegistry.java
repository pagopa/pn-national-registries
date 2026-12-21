package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.ipa.IpaClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.converter.IpaConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.ResultDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS05ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS23ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.IPAPecDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.IPAPecErrorDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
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

import java.nio.charset.Charset;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType.IMPRESA;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_ERROR_IPA;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_CHECKING_ITEMS_IPA;
import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.ipaToSqsDto;
import static it.pagopa.pn.national.registries.utils.DigitalAddressUtils.isValidEmail;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class IpaAddressRegistry implements AddressRegistry {

    private final IpaClient ipaClient;
    private final IpaConverter ipaConverter;
    private final PnNationalRegistriesSecretService pnNationalRegistriesSecretService;
    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final NationalRegistriesConfig nationalRegistriesConfig;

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
        return retrieveDigitalAddress(payload.getTaxId(), payload.getCorrelationId(), entity)
                .onErrorResume(error -> error instanceof WebClientResponseException exception
                                && exception.getStatusCode().value() == HttpStatus.BAD_REQUEST.value(),
                        error -> Mono.just(constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.ERROR, nationalRegistriesConfig.getBatchRequestTtl())))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    Mono<NationalRegistriesRequest> retrieveDigitalAddress(String taxId, String correlationId, NationalRegistriesRequest entity) {
        return getIpaPec(taxId, entity)
                .doOnNext(ipaPecDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.IPA, 1))
                .doOnNext(response -> {
                    if (((response.getDomicilioDigitale() == null &&
                            response.getDenominazione() == null &&
                            response.getCodEnte() == null &&
                            response.getTipo() == null) ||
                            !isValidEmail(response.getDomicilioDigitale())) && Objects.isNull(entity.getNextRegistry())) {
                        entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(GatewayConverter.ipaToSqsDto(correlationId, response), entity.getClientId())));
                    }
                    log.info("retrieved digital address from IPA for correlationId: {}", correlationId);
                    logCfWithAddressMetric(correlationId, GatewayDownstreamService.IPA, PG, DigitalAddressRecipientType.IMPRESA);
                    entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(GatewayConverter.ipaToSqsDto(correlationId, response), entity.getClientId())));
                })
                .map(unused -> entity)
                .doOnError(e -> gatewayUtils.logEServiceError(e, "can not retrieve digital address from IPA: {}"));
    }

    public Mono<IPAPecDto> getIpaPec(String taxId, NationalRegistriesRequest entity) {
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
                                    String originalResponse = gatewayUtils.convertToString(ws23ResponseDto);
                                    entity.setOriginalResponse(originalResponse);
                                });
                    } else {
                        String originalResponse = gatewayUtils.convertToString(ws23ResponseDto);
                        entity.setOriginalResponse(originalResponse);
                        return Mono.just(ipaConverter.convertToIpaPecDtoFromWS23(ws23ResponseDto));
                    }
                })
                .onErrorResume(this::isResponseDataEmpty, error -> Mono.fromSupplier(IPAPecDto::new));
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
