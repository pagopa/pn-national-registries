package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static it.pagopa.pn.national.registries.constant.DomicileType.DIGITAL;
import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AddressWorkflowDefinitionTest {

    private AddressWorkflowDefinition definition(boolean pecFallback) {
        NationalRegistriesConfig config = mock(NationalRegistriesConfig.class);
        when(config.isEnablePfPecFallbackFlow()).thenReturn(pecFallback);
        return new AddressWorkflowDefinition(config);
    }

    @Test
    void firstReturnsFirstRegistryForEachWorkflow() {
        AddressWorkflowDefinition definition = definition(true);

        assertEquals(ANPR, definition.first(PHYSICAL, PF));
        assertEquals(REGISTRO_IMPRESE, definition.first(PHYSICAL, PG));
        assertEquals(IPA, definition.first(DIGITAL, PG));
        assertEquals(INAD, definition.first(DIGITAL, PF));
    }

    @Test
    void nextReturnsFollowingRegistryInDigitalPgWorkflow() {
        AddressWorkflowDefinition definition = definition(false);

        assertEquals(Optional.of(INIPEC), definition.next(DIGITAL, PG, IPA));
        assertEquals(Optional.of(INAD), definition.next(DIGITAL, PG, INIPEC));
        assertEquals(Optional.empty(), definition.next(DIGITAL, PG, INAD));
    }

    @Test
    void nextIsEmptyForSingleStepWorkflows() {
        AddressWorkflowDefinition definition = definition(false);

        assertEquals(Optional.empty(), definition.next(PHYSICAL, PF, ANPR));
        assertEquals(Optional.empty(), definition.next(PHYSICAL, PG, REGISTRO_IMPRESE));
    }

    @Test
    void nextWithPfPecFallbackEnabledReturnsInipecAfterInad() {
        AddressWorkflowDefinition definition = definition(true);

        assertEquals(Optional.of(INIPEC), definition.next(DIGITAL, PF, INAD));
        assertEquals(Optional.empty(), definition.next(DIGITAL, PF, INIPEC));
    }

    @Test
    void nextWithPfPecFallbackDisabledIsEmptyAfterInad() {
        AddressWorkflowDefinition definition = definition(false);

        assertEquals(Optional.empty(), definition.next(DIGITAL, PF, INAD));
    }

    @Test
    void nextWithRegistryNotInWorkflowIsEmpty() {
        AddressWorkflowDefinition definition = definition(true);

        assertEquals(Optional.empty(), definition.next(PHYSICAL, PF, IPA));
    }

    @Test
    void fallbackFlagIsReadOnlyOnceAtStartup() {
        NationalRegistriesConfig config = mock(NationalRegistriesConfig.class);
        when(config.isEnablePfPecFallbackFlow()).thenReturn(true);
        AddressWorkflowDefinition definition = new AddressWorkflowDefinition(config);

        definition.first(DIGITAL, PF);
        definition.next(DIGITAL, PF, INAD);

        verify(config, times(1)).isEnablePfPecFallbackFlow();
    }
}