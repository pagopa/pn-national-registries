package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.convertToGetDigitalAddressIniPecRequest;

@Service
@RequiredArgsConstructor
public class InipecAddressRegistry implements AddressRegistry {

    private final NationalRegistriesConfig config;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final InfoCamereService infoCamereService;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.INIPEC;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.DIGITAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        if (config.isEnableOldInipecFlow()) {
            return infoCamereService.createBatchRequestByCf(
                    payload.getPnNationalRegistriesCxId(),
                    convertToGetDigitalAddressIniPecRequest(payload.getCorrelationId(), payload.getTaxId()),
                    MDC.get("AWS_messageId"),
                    payload.getReferenceRequestDate(),
                    RecipientType.fromString(payload.getRecipientType())
            ).then();
        }

        NationalRegistriesRequest item = constructNationalRegistriesRequest(
                payload,
                registry(),
                nextRegistry,
                RequestStatusEnum.NOT_WORKED,
                config.getBatchRequestTtl()
        );
        return requestsRepository.putRequest(item).then();
    }
}
