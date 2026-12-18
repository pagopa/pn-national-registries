package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.AnprConverter;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoCriteriRicercaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoDatiRichiestaE002;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.CounterRepositoryImpl;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import reactor.core.publisher.Mono;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.errorAnprToSqsDto;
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
    private final NationalRegistriesConfig nationalRegistriesConfig;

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
        if (Objects.isNull(payload.getReferenceRequestDate())) {
            return requestsRepository.putRequest(constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.ERROR, nationalRegistriesConfig.getBatchRequestTtl()))
                    .then();
        }
        return retrieveAddressFromAnpr(payload, nextRegistry)
                .then();
    }

    public Mono<Void> retrieveAddressFromAnpr(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        String cf = payload.getTaxId();
        String correlationId = payload.getCorrelationId();
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.WORKED, nationalRegistriesConfig.getBatchRequestTtl());
        return createRequest(payload)
                .flatMap(anprClient::callEService)
                .map(rispostaE002OK -> anprConverter.convertToGetAddressANPROK(rispostaE002OK, cf))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1))
                .map(getAddressANPROKDto -> GatewayConverter.anprToSqsDto(correlationId, getAddressANPROKDto))
                .doOnNext(addressSQSMessageDto -> {
                    if(Objects.nonNull(addressSQSMessageDto.getPhysicalAddress())){
                        logCfWithAddressMetric(correlationId, GatewayDownstreamService.ANPR, RecipientType.PF, null);
                    }
                })
                .onErrorResume(GatewayConverter.isAnprAddressNotFound, e -> {
                    log.info("correlationId: {} - ANPR - indirizzo non presente", correlationId);
                    logCfRequestedMetric(correlationId, GatewayDownstreamService.ANPR, 1);
                    return Mono.just(errorAnprToSqsDto(correlationId, e));
                })
                .doOnNext(codeSqsDto -> {
                    if ((Objects.nonNull(codeSqsDto) && !CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress())) || Objects.isNull(nextRegistry)) {
                        entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(codeSqsDto, payload.getPnNationalRegistriesCxId())));
                    }
                })
                .flatMap(unused -> requestsRepository.putRequest(entity).then())
                .doOnNext(result -> log.info("retrieved physical address from ANPR for correlationId: {}", correlationId))
                .doOnError(e -> gatewayUtils.logEServiceError(e, "can not retrieve physical address from ANPR: {}"));
    }

    private Mono<RichiestaE002> createRequest(PnAddressGatewayEvent.Payload request) {
        return counterRepository.getCounter("anpr")
                .map(s -> constructE002RequestDto(request, s.getCounter()));
    }

    private RichiestaE002 constructE002RequestDto(PnAddressGatewayEvent.Payload request, Long s) {
        RichiestaE002 richiesta = new RichiestaE002();
        richiesta.setIdOperazioneClient(s.toString());
        TipoCriteriRicercaE002 criteriRicercaE002 = new TipoCriteriRicercaE002();
        criteriRicercaE002.setCodiceFiscale(request.getTaxId());
        richiesta.setCriteriRicerca(criteriRicercaE002);

        TipoDatiRichiestaE002 datiRichiestaE002 = new TipoDatiRichiestaE002();
        datiRichiestaE002.setDataRiferimentoRichiesta(DateTimeFormatter.ofPattern(DATE_PATTERN)
                .withZone(ZoneId.systemDefault())
                .format(request.getReferenceRequestDate().toInstant()));
        datiRichiestaE002.setMotivoRichiesta(request.getCorrelationId());
        datiRichiestaE002.setCasoUso("C001");

        richiesta.setDatiRichiesta(datiRichiestaE002);
        return richiesta;
    }
}
