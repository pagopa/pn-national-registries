package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.utils.MDCUtils;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID;

@Service
@lombok.CustomLog
@RequiredArgsConstructor
public class AddressSearchOrchestrator {

    private final AddressWorkflowDefinition addressWorkflowDefinition;
    private final ValidateTaxIdUtils validateTaxIdUtils;
    private final GatewayUtils gatewayUtils;
    private final IpaAddressRegistry ipaAddressRegistry;
    private final InadAddressRegistry inadAddressRegistry;
    private final InipecAddressRegistry inipecAddressRegistry;
    private final AnprAddressRegistry anprAddressRegistry;
    private final RegistroImpreseAddressRegistry registroImpreseAddressRegistry;

    public Mono<Void> handleMessage(PnAddressGatewayEvent.Payload payload) {
        return Mono.defer(() -> {
            DomicileType domicileType = DomicileType.fromString(payload.getDomicileType());
            RecipientType recipientType = RecipientType.fromString(payload.getRecipientType());
            log.info("Handling address search: correlationId={}, domicileType={}, recipientType={}, registry={}",
                    payload.getCorrelationId(), domicileType, recipientType, payload.getRegistry());
            validateTaxIdUtils.validateTaxId(payload.getTaxId(), PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
            GatewayDownstreamService currentRegistry = Objects.isNull(payload.getRegistry())
                    ? addressWorkflowDefinition.first(domicileType, recipientType)
                    : payload.getRegistry();
            addressWorkflowDefinition.validateRegistry(domicileType, recipientType, currentRegistry);
            GatewayDownstreamService nextRegistry = addressWorkflowDefinition.next(domicileType, recipientType, currentRegistry).orElse(null);
            log.info("Address search workflow: correlationId={}, currentRegistry={}, nextRegistry={}", payload.getCorrelationId(), currentRegistry, nextRegistry);
            return switch (currentRegistry) {
                case ANPR -> anprAddressRegistry.submit(payload, nextRegistry);
                case REGISTRO_IMPRESE -> registroImpreseAddressRegistry.submit(payload, nextRegistry);
                case IPA -> ipaAddressRegistry.submit(payload, nextRegistry);
                case INAD -> inadAddressRegistry.submit(payload, nextRegistry);
                case INIPEC -> inipecAddressRegistry.submit(payload, nextRegistry);
            };
        }).contextWrite(context -> gatewayUtils.enrichFluxContext(
                context,
                MDCUtils.retrieveMDCContextMap()
        ));
    }
}
