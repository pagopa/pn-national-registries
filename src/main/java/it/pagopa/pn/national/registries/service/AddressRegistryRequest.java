package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AddressRegistryRequest {
    private PnAddressGatewayEvent.Payload payload;
    private GatewayDownstreamService nextRegistry;
}
