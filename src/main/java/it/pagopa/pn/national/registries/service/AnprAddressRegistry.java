package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.AnprConverter;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoCriteriRicercaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoDatiRichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPRRequestBodyDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.anpr.AnprResponseKO;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.CounterRepositoryImpl;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.Charset;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.convertToGetAddressAnprRequest;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class AnprAddressRegistry implements AddressRegistry {

    private static final String DATE_PATTERN = "yyyy-MM-dd";

    private final AnprConverter anprConverter;
    private final AnprClient anprClient;
    private final CounterRepositoryImpl counterRepository;
    private final GatewayUtils gatewayUtils;
    private final NationalRegistriesRequestsRepository requestsRepository;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.ANPR;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.PHYSICAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        return lookupPhysicalAddress(payload)
                .map(result -> buildWorkedRequest(payload, result))
                .onErrorResume(
                        error -> error instanceof PnNationalRegistriesException exception
                                && exception.getStatusCode() == HttpStatus.BAD_REQUEST,
                        error -> Mono.just(constructNationalRegistriesRequest(
                                payload, registry(), null, RequestStatusEnum.ERROR)))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    private Mono<CodeSqsDto> lookupPhysicalAddress(PnAddressGatewayEvent.Payload payload) {
        var correlationId = payload.getCorrelationId();
        return Mono.just(payload)
                .map(GatewayConverter::toAddressRequestBodyDto)
                .flatMap(request -> getAddressANPR(convertToGetAddressAnprRequest(request)))
                .doOnNext(response -> logCfRequestedMetric(correlationId, registry(), 1))
                .map(response -> GatewayConverter.anprToSqsDto(correlationId, response))
                .doOnNext(address -> {
                    if (address.getPhysicalAddress() != null) {
                        logCfWithAddressMetric(correlationId, registry(), RecipientType.PF, null);
                    }
                })
                .onErrorResume(GatewayConverter.isAnprAddressNotFound, error -> {
                    logCfRequestedMetric(correlationId, registry(), 1);
                    return Mono.just(GatewayConverter.errorAnprToSqsDto(correlationId, error));
                })
                .doOnNext(result -> log.info("retrieved physical address from ANPR for correlationId: {}", correlationId))
                .doOnError(error -> gatewayUtils.logEServiceError(error, "can not retrieve physical address from ANPR: {}"));
    }

    private NationalRegistriesRequest buildWorkedRequest(PnAddressGatewayEvent.Payload payload, CodeSqsDto result) {
        var item = constructNationalRegistriesRequest(payload, registry(), null, RequestStatusEnum.WORKED);
        item.setResultPayload(gatewayUtils.convertGatewayResponseToString(
                new GatewayResponse(result, payload.getPnNationalRegistriesCxId())));
        return item;
    }

    public Mono<GetAddressANPROKDto> getAddressANPR(GetAddressANPRRequestBodyDto request) {
        String cf = request.getFilter().getTaxId();

        if (Objects.isNull(request.getFilter().getReferenceRequestDate())) {
            throw new PnNationalRegistriesException("ReferenceRequestDate cannot be empty", HttpStatus.BAD_REQUEST.value(),
                    HttpStatus.BAD_REQUEST.getReasonPhrase(), null, null,
                    Charset.defaultCharset(), AnprResponseKO.class);
        }

        return createRequest(request)
                .flatMap(anprClient::callEService)
                .map(rispostaE002OK -> anprConverter.convertToGetAddressANPROK(rispostaE002OK, cf));
    }

    private Mono<RichiestaE002> createRequest(GetAddressANPRRequestBodyDto request) {
        return counterRepository.getCounter("anpr")
                .map(s -> constructE002RequestDto(request, s.getCounter()));
    }

    private RichiestaE002 constructE002RequestDto(GetAddressANPRRequestBodyDto request, Long s) {
        RichiestaE002 richiesta = new RichiestaE002();
        richiesta.setIdOperazioneClient(s.toString());
        TipoCriteriRicercaE002 criteriRicercaE002 = new TipoCriteriRicercaE002();
        criteriRicercaE002.setCodiceFiscale(request.getFilter().getTaxId());
        richiesta.setCriteriRicerca(criteriRicercaE002);

        TipoDatiRichiestaE002 datiRichiestaE002 = new TipoDatiRichiestaE002();
        datiRichiestaE002.setDataRiferimentoRichiesta(DateTimeFormatter.ofPattern(DATE_PATTERN)
                .withZone(ZoneId.systemDefault())
                .format(request.getFilter().getReferenceRequestDate().toInstant()));
        datiRichiestaE002.setMotivoRichiesta(request.getFilter().getRequestReason());
        datiRichiestaE002.setCasoUso("C001");

        richiesta.setDatiRichiesta(datiRichiestaE002);
        return richiesta;
    }
}
