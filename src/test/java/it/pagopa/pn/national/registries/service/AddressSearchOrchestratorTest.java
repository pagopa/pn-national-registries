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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.test.StepVerifier;
import reactor.test.publisher.PublisherProbe;

import java.util.Map;

import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.*;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AddressSearchOrchestratorTest {

    private static final String PF_TAX_ID = "RSSMRA80A01H501U";
    private static final String PG_TAX_ID = "12345678903";

    @Mock
    private ValidateTaxIdUtils validateTaxIdUtils;
    @Mock
    private GatewayUtils gatewayUtils;
    @Mock
    private IpaAddressRegistry ipaAddressRegistry;
    @Mock
    private InadAddressRegistry inadAddressRegistry;
    @Mock
    private InipecAddressRegistry inipecAddressRegistry;
    @Mock
    private AnprAddressRegistry anprAddressRegistry;

    @BeforeEach
    void setUp() {
        when(gatewayUtils.enrichFluxContext(any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private AddressSearchOrchestrator orchestrator(AddressWorkflowDefinition workflow) {
        return new AddressSearchOrchestrator(workflow, validateTaxIdUtils, gatewayUtils,
                ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry);
    }

    private PnAddressGatewayEvent.Payload payload(DomicileType domicileType, RecipientType recipientType,
                                                  GatewayDownstreamService registry) {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("correlationId")
                .taxId(recipientType == PF ? PF_TAX_ID : PG_TAX_ID)
                .domicileType(domicileType.name())
                .recipientType(recipientType.name())
                .pnNationalRegistriesCxId("cxId")
                .registry(registry)
                .build();
    }

    @ParameterizedTest(name = "{0} {1}: requested={3}, current={4}, next={5}, PF fallback={2}")
    @CsvSource(nullValues = "NONE", value = {
            "PHYSICAL, PF, false, NONE,   ANPR,   NONE",
            "DIGITAL,  PG, false, NONE,   IPA,    INIPEC",
            "DIGITAL,  PG, false, INIPEC, INIPEC, INAD",
            "DIGITAL,  PG, false, INAD,   INAD,   NONE",
            "DIGITAL,  PF, false, NONE,   INAD,   NONE",
            "DIGITAL,  PF, true,  NONE,   INAD,   INIPEC",
            "DIGITAL,  PF, true,  INIPEC, INIPEC, NONE"
    })
    void handleMessageRoutesToCurrentRegistryWithNextRegistry(
            DomicileType domicileType, RecipientType recipientType, boolean pfPecFallback,
            GatewayDownstreamService requestedRegistry, GatewayDownstreamService currentRegistry,
            GatewayDownstreamService nextRegistry) {
        var config = new NationalRegistriesConfig();
        config.setEnablePfPecFallbackFlow(pfPecFallback);
        var workflow = spy(new AddressWorkflowDefinition(config));
        var payload = payload(domicileType, recipientType, requestedRegistry);
        Map<GatewayDownstreamService, AddressRegistry> registries = Map.of(
                ANPR, anprAddressRegistry, IPA, ipaAddressRegistry,
                INAD, inadAddressRegistry, INIPEC, inipecAddressRegistry);
        var registry = registries.get(currentRegistry);
        PublisherProbe<Void> submission = PublisherProbe.empty();
        when(registry.submit(same(payload), eq(nextRegistry))).thenReturn(submission.mono());

        StepVerifier.create(orchestrator(workflow).handleMessage(payload))
                .verifyComplete();

        submission.assertWasSubscribed();
        var order = inOrder(validateTaxIdUtils, registry);
        order.verify(validateTaxIdUtils)
                .validateTaxId(payload.getTaxId(), PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);
        order.verify(registry).submit(same(payload), eq(nextRegistry));
        verifyNoMoreInteractions(anprAddressRegistry, ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry);

        if (requestedRegistry == null) {
            verify(workflow).first(domicileType, recipientType);
        } else {
            verify(workflow, never()).first(any(), any());
        }
    }

    @Test
    void handleMessageStopsBeforeRoutingWhenTaxIdValidationFails() {
        var workflow = mock(AddressWorkflowDefinition.class);
        var payload = payload(PHYSICAL, PF, null);
        var validationFailure = new IllegalArgumentException("Invalid tax ID");
        doThrow(validationFailure).when(validateTaxIdUtils)
                .validateTaxId(PF_TAX_ID, PROCESS_NAME_AGENZIA_ENTRATE_CHECK_TAX_ID, false);

        StepVerifier.create(orchestrator(workflow).handleMessage(payload))
                .expectErrorSatisfies(error -> assertSame(validationFailure, error))
                .verify();

        verifyNoInteractions(workflow, anprAddressRegistry, ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry);
    }
}