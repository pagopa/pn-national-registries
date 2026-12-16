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
class AddressSearchOrchestatorTest {

    private static final String TAX_ID = "RSSMRA80A01H501U";

    @Mock
    private AddressWorkflowDefinition addressWorkflowDefinition;
    @Mock
    private ValidateTaxIdUtils validateTaxIdUtils;
    @Mock
    private GatewayUtils gatewayUtils;
    @Mock
    private InadAddressRegistry inadAddressRegistry;

    private AddressSearchOrchestator orchestator;

    @BeforeEach
    void setUp() {
        orchestator = new AddressSearchOrchestator(addressWorkflowDefinition, validateTaxIdUtils, gatewayUtils, inadAddressRegistry);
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

        StepVerifier.create(orchestator.handleMessage(payload(DomicileType.PHYSICAL, RecipientType.PF, null)))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition).first(DomicileType.PHYSICAL, RecipientType.PF);
        verify(addressWorkflowDefinition).next(DomicileType.PHYSICAL, RecipientType.PF, GatewayDownstreamService.ANPR);
    }

    @Test
    void handleMessageWithRegistryDoesNotCallFirst() {
        when(addressWorkflowDefinition.next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC))
                .thenReturn(Optional.of(GatewayDownstreamService.INAD));

        StepVerifier.create(orchestator.handleMessage(
                payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC)))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition, never()).first(any(), any());
        verify(addressWorkflowDefinition).next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
    }

    @Test
    void handleMessageWithInadRegistryCallsInadAddressRegistrySubmit() {
        PnAddressGatewayEvent.Payload payload = payload(
                DomicileType.DIGITAL, RecipientType.PF, GatewayDownstreamService.INAD);
        when(addressWorkflowDefinition.next(
                DomicileType.DIGITAL, RecipientType.PF, GatewayDownstreamService.INAD))
                .thenReturn(Optional.of(GatewayDownstreamService.INIPEC));
        when(inadAddressRegistry.submit(payload, GatewayDownstreamService.INIPEC))
                .thenReturn(Mono.empty());

        StepVerifier.create(orchestator.handleMessage(payload)).verifyComplete();

        verify(inadAddressRegistry).submit(payload, GatewayDownstreamService.INIPEC);
    }

    @Test
    void handleMessageShouldPropagateRegistryError() {
        PnAddressGatewayEvent.Payload payload =
                payload(DomicileType.DIGITAL, RecipientType.PF, GatewayDownstreamService.INAD);
        RuntimeException error = new RuntimeException("INAD unavailable");

        when(addressWorkflowDefinition.next(
                DomicileType.DIGITAL, RecipientType.PF, GatewayDownstreamService.INAD))
                .thenReturn(Optional.empty());
        when(inadAddressRegistry.submit(payload, null))
                .thenReturn(Mono.error(error));

        StepVerifier.create(orchestator.handleMessage(payload))
                .expectErrorMatches(actual -> actual == error)
                .verify();

        verify(inadAddressRegistry).submit(payload, null);
    }

    @Test
    void handleMessageShouldStopWhenTaxIdValidationFails() {
        PnAddressGatewayEvent.Payload payload =
                payload(DomicileType.DIGITAL, RecipientType.PF, null);
        IllegalArgumentException error = new IllegalArgumentException("Invalid taxId");

        doThrow(error).when(validateTaxIdUtils).validateTaxId(
                TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);

        StepVerifier.create(orchestator.handleMessage(payload))
                .expectErrorMatches(actual -> actual == error)
                .verify();

        verifyNoInteractions(addressWorkflowDefinition, inadAddressRegistry);
    }
}