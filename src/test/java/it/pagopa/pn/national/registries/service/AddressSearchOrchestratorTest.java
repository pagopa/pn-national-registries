package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Optional;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AddressSearchOrchestratorTest {

    private static final String TAX_ID = "RSSMRA80A01H501U";

    @Mock
    private AddressWorkflowDefinition addressWorkflowDefinition;
    @Mock
    private ValidateTaxIdUtils validateTaxIdUtils;
    @Mock
    private GatewayUtils gatewayUtils;
    @Mock
    private IpaAddressRegistry ipaAddressRegistry;

    private AddressSearchOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new AddressSearchOrchestrator(addressWorkflowDefinition, validateTaxIdUtils, gatewayUtils, ipaAddressRegistry);
        lenient().when(gatewayUtils.enrichFluxContext(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private PnAddressGatewayEvent.Payload payload(DomicileType domicileType, RecipientType recipientType,GatewayDownstreamService registry) {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("correlationId")
                .taxId(TAX_ID)
                .domicileType(domicileType.name())
                .recipientType(recipientType.name())
                .pnNationalRegistriesCxId("cxId")
                .registry(registry)
                .build();
    }

    @Test
    void handleMessageWithNullRegistryUsesFirstRegistry() {
        when(addressWorkflowDefinition.first(DomicileType.PHYSICAL, RecipientType.PF))
                .thenReturn(GatewayDownstreamService.ANPR);
        when(addressWorkflowDefinition.next(DomicileType.PHYSICAL, RecipientType.PF, GatewayDownstreamService.ANPR))
                .thenReturn(Optional.empty());

        StepVerifier.create(orchestrator.handleMessage(payload(DomicileType.PHYSICAL, RecipientType.PF, null)))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition).first(DomicileType.PHYSICAL, RecipientType.PF);
        verify(addressWorkflowDefinition).next(DomicileType.PHYSICAL, RecipientType.PF, GatewayDownstreamService.ANPR);
    }

    @Test
    void handleDigitalPgUsesIpaWithInipecAsNextRegistry() {
        var workflow = new AddressWorkflowDefinition(new NationalRegistriesConfig());
        var handler = new AddressSearchOrchestrator(workflow, validateTaxIdUtils, gatewayUtils, ipaAddressRegistry);
        var payload = payload(DomicileType.DIGITAL, RecipientType.PG, null);
        when(ipaAddressRegistry.submit(payload, GatewayDownstreamService.INIPEC)).thenReturn(Mono.empty());

        StepVerifier.create(handler.handleMessage(payload)).verifyComplete();

        verify(ipaAddressRegistry).submit(payload, GatewayDownstreamService.INIPEC);
    }

    @Test
    void handleMessageWithRegistryDoesNotCallFirst() {
        when(addressWorkflowDefinition.next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC))
                .thenReturn(Optional.of(GatewayDownstreamService.INAD));

        StepVerifier.create(orchestrator.handleMessage(
                payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC)))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition, never()).first(any(), any());
        verify(addressWorkflowDefinition).next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
    }
}