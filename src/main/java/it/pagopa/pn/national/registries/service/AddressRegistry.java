package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import reactor.core.publisher.Mono;

public interface AddressRegistry {
    GatewayDownstreamService registry();
    DomicileType addressType();
    Mono<Void> submit(PnAddressGatewayEvent.Payload request, GatewayDownstreamService nextRegistry);
}

