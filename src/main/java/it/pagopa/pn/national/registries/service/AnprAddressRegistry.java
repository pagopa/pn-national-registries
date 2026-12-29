package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.AnprConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.CounterRepositoryImpl;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.util.Date;
import java.util.Objects;
import java.util.regex.Pattern;

import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.AddressRegistryUtils.handleRegistryError;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class AnprAddressRegistry implements AddressRegistry {

    public static final Pattern ANPR_CF_NOT_FOUND = Pattern.compile("(\"codiceErroreAnomalia\")\\s*:\\s*\"(EN122)\"", Pattern.CASE_INSENSITIVE);

    private final AnprConverter anprConverter;
    private final AnprClient anprClient;
    private final CounterRepositoryImpl counterRepository;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final AddressRegistryUtils addressRegistryUtils;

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
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.WORKED, nationalRegistriesConfig.getBatchRequestTtl());
        if (Objects.isNull(payload.getReferenceRequestDate())) {
            return requestsRepository.putRequest(constructNationalRegistriesRequest(payload, registry(), nextRegistry, RequestStatusEnum.ERROR, nationalRegistriesConfig.getBatchRequestTtl())).then();
        }
        return processAddress(payload.getTaxId(), payload.getCorrelationId(), payload.getReferenceRequestDate(), entity)
                .onErrorResume(error -> handleRegistryError(error, payload, registry(), nextRegistry, nationalRegistriesConfig.getBatchRequestTtl()))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    private Mono<NationalRegistriesRequest> processAddress(String taxId, String correlationId, Date referenceRequestDate, NationalRegistriesRequest entity) {
        return retrieveAddress(taxId, correlationId, referenceRequestDate, entity)
                .map(response -> addressRegistryUtils.toCodeSqsDto(
                        correlationId,
                        registry(),
                        addressType(),
                        anprConverter.convertAnprToPhysicalAddress(response),
                        null
                ))
                .onErrorResume(this::isAnprAddressNotFound, e -> {
                    log.info("correlationId: {} - ANPR - indirizzo non presente", correlationId);
                    logCfRequestedMetric(correlationId, registry(), 1);
                    return Mono.just(addressRegistryUtils.toCodeSqsDto(
                            correlationId,
                            registry(),
                            addressType(),
                            null,
                            null
                    ));
                })
                .doOnNext(codeSqsDto -> addressRegistryUtils.processGatewayResponse(correlationId, entity, RecipientType.PF, codeSqsDto))
                .doOnError(e -> addressRegistryUtils.logEServiceError(e, "can not retrieve physical address from ANPR: {}"))
                .thenReturn(entity);
    }

    public Mono<GetAddressANPROKDto> retrieveAddress(String taxId, String correlationId, Date referenceRequestDate, NationalRegistriesRequest entity) {
        return createRequest(taxId, correlationId, referenceRequestDate)
                .flatMap(anprClient::callEService)
                .map(rispostaE002OK -> anprConverter.convertToGetAddressANPROK(rispostaE002OK, taxId, entity))
                .doOnNext(getAddressANPROKDto -> logCfRequestedMetric(correlationId, registry(), 1));
    }

    public boolean isAnprAddressNotFound(Throwable throwable) {
        return throwable instanceof PnNationalRegistriesException exception && exception.getStatusCode() == HttpStatus.NOT_FOUND
                && StringUtils.hasText(exception.getResponseBodyAsString())
                && ANPR_CF_NOT_FOUND.matcher(exception.getResponseBodyAsString()).find();
    }

    private Mono<RichiestaE002> createRequest(String taxId, String correlationId, Date referenceRequestDate) {
        return counterRepository.getCounter("anpr")
                .map(s -> anprConverter.constructE002RequestDto(taxId, correlationId, referenceRequestDate, s.getCounter()));
    }

    public PhysicalAddressResponseDto convertAnprResponseToInternalRecipientAddress(GetAddressANPROKDto res, String correlationId, Integer recIndex) {
        return anprConverter.convertAnprResponseToInternalRecipientAddress(res, correlationId, recIndex);
    }
}
