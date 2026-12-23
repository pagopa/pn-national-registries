package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AddressSearchOrchestratorTest {

    private static final String TAX_ID = "12345678901";
    private static final String CORRELATION_ID = "correlation-id";

    @Mock
    private NationalRegistriesConfig config;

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

    @Mock
    private RegistroImpreseAddressRegistry registroImpreseAddressRegistry;

    private AddressSearchOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        initializeOrchestrator(false);
    }

    private void initializeOrchestrator(boolean enablePfFallback) {
        lenient().when(config.isEnablePfPecFallbackFlow()).thenReturn(enablePfFallback);
        var workflowDefinition = new AddressWorkflowDefinition(config);
        orchestrator = new AddressSearchOrchestrator(
                workflowDefinition,
                validateTaxIdUtils,
                gatewayUtils,
                ipaAddressRegistry,
                inadAddressRegistry,
                inipecAddressRegistry,
                anprAddressRegistry,
                registroImpreseAddressRegistry
        );

        lenient().when(gatewayUtils.enrichFluxContext(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private PnAddressGatewayEvent.Payload payload(String domicileType, String recipientType, GatewayDownstreamService registry) {
        return PnAddressGatewayEvent.Payload.builder()
                .taxId(TAX_ID)
                .correlationId(CORRELATION_ID)
                .domicileType(domicileType)
                .recipientType(recipientType)
                .registry(registry)
                .build();
    }

    @Test
    void startsFromIpaWithInipecAsNextWhenRegistryIsNullForDigitalPg() {
        var payload = payload("DIGITAL", "PG", null);

        when(ipaAddressRegistry.submit(payload, INIPEC)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(ipaAddressRegistry).submit(payload, INIPEC);

        verifyNoInteractions(inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry, registroImpreseAddressRegistry);
    }

    @Test
    void startsFromInadWhenRegistryIsNullForDigitalPf() {
        var payload = payload("DIGITAL", "PF", null);

        when(inadAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(inadAddressRegistry).submit(payload, null);

        verifyNoInteractions(ipaAddressRegistry, inipecAddressRegistry);
    }

    @Test
    void startsFromInadWithInipecAsNextWhenPfFallbackEnabled() {
        initializeOrchestrator(true);

        var payload = payload("DIGITAL", "PF", null);

        when(inadAddressRegistry.submit(payload, INIPEC)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(inadAddressRegistry).submit(payload, INIPEC);

        verifyNoInteractions(ipaAddressRegistry, inipecAddressRegistry);
    }

    @Test
    void startsFromAnprWhenRegistryIsNullForPhysicalPf() {
        var payload = payload("PHYSICAL", "PF", null);

        when(anprAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(anprAddressRegistry).submit(payload, null);

        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry, registroImpreseAddressRegistry);
    }

    @Test
    void startsFromRegistroImpreseWhenRegistryIsNullForPhysicalPg() {
        var payload = payload("PHYSICAL", "PG", null);

        when(registroImpreseAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(registroImpreseAddressRegistry).submit(payload, null);

        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry);
    }

    @Test
    void usesIpaWithInipecAsNextForDigitalPg() {
        var payload = payload("DIGITAL", "PG", IPA);
        when(ipaAddressRegistry.submit(payload, INIPEC)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(ipaAddressRegistry).submit(payload, INIPEC);

        verifyNoInteractions(inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry, registroImpreseAddressRegistry);
    }

    @Test
    void usesInipecWithInadAsNextForDigitalPg() {
        var payload = payload("DIGITAL", "PG", INIPEC);
        when(inipecAddressRegistry.submit(payload, INAD)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(inipecAddressRegistry).submit(payload, INAD);

        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry);
    }

    @Test
    void usesInadWithoutNextForDigitalPg() {
        var payload = payload("DIGITAL", "PG", INAD);

        when(inadAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(inadAddressRegistry).submit(payload, null);
        verifyNoInteractions(ipaAddressRegistry, inipecAddressRegistry);
    }

    @Test
    void usesInipecWithoutNextForDigitalPfWithFallbackEnabled() {
        initializeOrchestrator(true);
        var payload = payload("DIGITAL", "PF", INIPEC);
        when(inipecAddressRegistry.submit(payload, null)).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator.handleMessage(payload))
                .verifyComplete();

        verify(inipecAddressRegistry).submit(payload, null);
        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry);
    }

    @Test
    void propagatesTaxIdValidationErrorWithoutCallingRegistries() {
        var payload = payload("DIGITAL", "PF", null);
        var failure = new IllegalArgumentException("Invalid taxId");
        doThrow(failure).when(validateTaxIdUtils).validateTaxId(eq(TAX_ID), any(), eq(false));

        StepVerifier.create(orchestrator.handleMessage(payload))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry, registroImpreseAddressRegistry);
    }

    @ParameterizedTest
    @CsvSource({
            "DIGITAL, PF, IPA",
            "PHYSICAL, PF, IPA",
            "PHYSICAL, PF, INIPEC",
            "PHYSICAL, PG, INAD",
            "DIGITAL, PG, ANPR",
            "DIGITAL, PG, REGISTRO_IMPRESE"
    })
    void rejectsRegistryNotAllowedForWorkflow(String domicileType, String recipientType, GatewayDownstreamService registry) {

        var payload = payload(domicileType, recipientType, registry);

        StepVerifier.create(orchestrator.handleMessage(payload))
                .expectError(PnInternalException.class)
                .verify();

        verifyNoInteractions(ipaAddressRegistry, inadAddressRegistry, inipecAddressRegistry, anprAddressRegistry, registroImpreseAddressRegistry);
    }

    @Test
    void propagatesIpaErrorWithoutCallingNextRegistry() {
        var payload = payload("DIGITAL", "PG", IPA);
        var failure = new IllegalStateException("IPA unavailable");
        when(ipaAddressRegistry.submit(payload, INIPEC)).thenReturn(Mono.error(failure));

        StepVerifier.create(orchestrator.handleMessage(payload))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verify(ipaAddressRegistry).submit(payload, INIPEC);

        verifyNoInteractions(inipecAddressRegistry, inadAddressRegistry, anprAddressRegistry, registroImpreseAddressRegistry);
    }
}
