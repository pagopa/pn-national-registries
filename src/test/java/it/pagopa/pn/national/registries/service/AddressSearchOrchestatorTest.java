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
    private InipecAddressRegistry inipecAddressRegistry;
    @Mock
    private AnprAddressRegistry anprAddressRegistry;

    private AddressSearchOrchestator orchestator;

    @BeforeEach
    void setUp() {
        orchestator = new AddressSearchOrchestator(addressWorkflowDefinition, validateTaxIdUtils, gatewayUtils,
                inipecAddressRegistry, anprAddressRegistry);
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
        var payload = payload(DomicileType.PHYSICAL, RecipientType.PF, null);
        when(addressWorkflowDefinition.first(DomicileType.PHYSICAL, RecipientType.PF))
                .thenReturn(GatewayDownstreamService.ANPR);
        when(addressWorkflowDefinition.next(DomicileType.PHYSICAL, RecipientType.PF, GatewayDownstreamService.ANPR))
                .thenReturn(Optional.empty());
        when(anprAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestator.handleMessage(payload))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition).first(DomicileType.PHYSICAL, RecipientType.PF);
        verify(addressWorkflowDefinition).next(DomicileType.PHYSICAL, RecipientType.PF, GatewayDownstreamService.ANPR);
        verify(anprAddressRegistry).submit(payload, null);
    }

    @Test
    void handleMessageWithRegistryDoesNotCallFirst() {
        var payload = payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
        when(addressWorkflowDefinition.next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC))
                .thenReturn(Optional.of(GatewayDownstreamService.INAD));
        when(inipecAddressRegistry.submit(payload, GatewayDownstreamService.INAD)).thenReturn(Mono.empty());

        StepVerifier.create(orchestator.handleMessage(payload))
                .verifyComplete();

        verify(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        verify(addressWorkflowDefinition, never()).first(any(), any());
        verify(addressWorkflowDefinition).next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
        verify(inipecAddressRegistry).submit(payload, GatewayDownstreamService.INAD);
    }

    @Test
    void handleMessagePropagatesRegistryError() {
        var payload = payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
        var failure = new IllegalStateException("persistence failed");
        when(addressWorkflowDefinition.next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC))
                .thenReturn(Optional.empty());
        when(inipecAddressRegistry.submit(payload, null)).thenReturn(Mono.error(failure));

        StepVerifier.create(orchestator.handleMessage(payload))
                .expectErrorSatisfies(e -> org.junit.jupiter.api.Assertions.assertSame(failure, e))
                .verify();
    }

    @Test
    void handleMessageDoesNotCallInipecForOtherRegistries() {
        var payload = payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.IPA);
        when(addressWorkflowDefinition.next(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.IPA))
                .thenReturn(Optional.of(GatewayDownstreamService.INIPEC));

        StepVerifier.create(orchestator.handleMessage(payload)).verifyComplete();

        verifyNoInteractions(inipecAddressRegistry);
    }

    @Test
    void handleMessageFailsOnInvalidTaxId() {
        var payload = payload(DomicileType.DIGITAL, RecipientType.PG, GatewayDownstreamService.INIPEC);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("invalid taxId"))
                .when(validateTaxIdUtils).validateTaxId(TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);

        StepVerifier.create(orchestator.handleMessage(payload))
                .expectError(IllegalArgumentException.class)
                .verify();

        verifyNoInteractions(inipecAddressRegistry);
    }
}