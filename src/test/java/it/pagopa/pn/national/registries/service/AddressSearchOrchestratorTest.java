package it.pagopa.pn.national.registries.service;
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
    private RegistroImpreseAddressRegistry registroImpreseAddressRegistry;

    private AddressSearchOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new AddressSearchOrchestrator(addressWorkflowDefinition, validateTaxIdUtils, gatewayUtils, registroImpreseAddressRegistry);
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

    @Test
    void handleMessageWithRegistroImpreseDelegatesToRegistryWithNextRegistry() {
        PnAddressGatewayEvent.Payload payload =
                payload(DomicileType.PHYSICAL, RecipientType.PG, GatewayDownstreamService.REGISTRO_IMPRESE);
        when(addressWorkflowDefinition.next(DomicileType.PHYSICAL, RecipientType.PG, GatewayDownstreamService.REGISTRO_IMPRESE))
                .thenReturn(Optional.of(GatewayDownstreamService.INAD));
        when(registroImpreseAddressRegistry.submit(payload, GatewayDownstreamService.INAD))
                .thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(addressWorkflowDefinition, never()).first(any(), any());
        verify(registroImpreseAddressRegistry).submit(payload, GatewayDownstreamService.INAD);
    }

    @Test
    void handleMessageWithRegistroImpreseAsFirstRegistryPassesNullWhenNoNextRegistry() {
        PnAddressGatewayEvent.Payload payload = payload(DomicileType.PHYSICAL, RecipientType.PG, null);
        when(addressWorkflowDefinition.first(DomicileType.PHYSICAL, RecipientType.PG))
                .thenReturn(GatewayDownstreamService.REGISTRO_IMPRESE);
        when(addressWorkflowDefinition.next(DomicileType.PHYSICAL, RecipientType.PG, GatewayDownstreamService.REGISTRO_IMPRESE))
                .thenReturn(Optional.empty());
        when(registroImpreseAddressRegistry.submit(payload, null))
                .thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(addressWorkflowDefinition).first(DomicileType.PHYSICAL, RecipientType.PG);
        verify(registroImpreseAddressRegistry).submit(payload, null);
    }

    @Test
    void handleMessageWithRegistroImpresePropagatesRegistryError() {
        PnAddressGatewayEvent.Payload payload =
                payload(DomicileType.PHYSICAL, RecipientType.PG, GatewayDownstreamService.REGISTRO_IMPRESE);
        IllegalStateException error = new IllegalStateException("registry failure");
        when(addressWorkflowDefinition.next(DomicileType.PHYSICAL, RecipientType.PG, GatewayDownstreamService.REGISTRO_IMPRESE))
                .thenReturn(Optional.empty());
        when(registroImpreseAddressRegistry.submit(payload, null))
                .thenReturn(Mono.error(error));

        StepVerifier.create(orchestrator.handleMessage(payload))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();
    }
}