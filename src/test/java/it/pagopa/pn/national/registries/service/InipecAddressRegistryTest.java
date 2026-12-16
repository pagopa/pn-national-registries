package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.BatchRequest;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetDigitalAddressIniPECRequestBodyDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InipecAddressRegistryTest {

    private static final String MESSAGE_ID_KEY = "AWS_messageId";
    private static final Instant REFERENCE_DATE = Instant.parse("2026-01-15T10:30:00Z");

    @Mock
    private NationalRegistriesConfig config;
    @Mock
    private NationalRegistriesRequestsRepository requestsRepository;
    @Mock
    private InfoCamereService infoCamereService;
    @InjectMocks
    private InipecAddressRegistry addressRegistry;

    @Test
    void identifiesInipecAsADigitalAddressRegistry() {
        assertEquals(GatewayDownstreamService.INIPEC, addressRegistry.registry());
        assertEquals(DomicileType.DIGITAL, addressRegistry.addressType());
    }

    @Test
    void submitCreatesInfoCamereBatchWhenLegacyFlowIsEnabled() {
        var payload = payload();
        var dtoCaptor = ArgumentCaptor.forClass(GetDigitalAddressIniPECRequestBodyDto.class);
        String messageId = "test-message-id";
        when(config.isEnableOldInipecFlow()).thenReturn(true);
        when(infoCamereService.createBatchRequestByCf(
                eq(payload.getPnNationalRegistriesCxId()), any(), eq(messageId),
                eq(payload.getReferenceRequestDate()), eq(RecipientType.PG)))
                .thenReturn(Mono.just(new BatchRequest()));

        String previousMessageId = MDC.get(MESSAGE_ID_KEY);
        MDC.put(MESSAGE_ID_KEY, messageId);
        try {
            StepVerifier.create(addressRegistry.submit(payload, GatewayDownstreamService.INAD)).verifyComplete();
        } finally {
            if (previousMessageId == null) {
                MDC.remove(MESSAGE_ID_KEY);
            } else {
                MDC.put(MESSAGE_ID_KEY, previousMessageId);
            }
        }

        verify(infoCamereService).createBatchRequestByCf(
                eq(payload.getPnNationalRegistriesCxId()), dtoCaptor.capture(), eq(messageId),
                eq(payload.getReferenceRequestDate()), eq(RecipientType.PG));
        var filter = dtoCaptor.getValue().getFilter();
        assertEquals(payload.getCorrelationId(), filter.getCorrelationId());
        assertEquals(payload.getTaxId(), filter.getTaxId());
        verifyNoInteractions(requestsRepository);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = GatewayDownstreamService.class, names = "INAD")
    void submitPersistsNotWorkedRequestWhenLegacyFlowIsDisabled(GatewayDownstreamService nextRegistry) {
        var payload = payload();
        var itemCaptor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        when(config.isEnableOldInipecFlow()).thenReturn(false);
        when(requestsRepository.putRequest(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0, NationalRegistriesRequest.class)));

        StepVerifier.create(addressRegistry.submit(payload, nextRegistry)).verifyComplete();

        verify(requestsRepository).putRequest(itemCaptor.capture());
        var item = itemCaptor.getValue();
        assertEquals(payload.getCorrelationId(), item.getCorrelationId());
        assertEquals(payload.getTaxId(), item.getTaxId());
        assertEquals(payload.getDomicileType(), item.getDomicileType());
        assertEquals(payload.getRecipientType(), item.getRecipientType());
        assertEquals(payload.getPnNationalRegistriesCxId(), item.getClientId());
        assertEquals(REFERENCE_DATE.toString(), item.getReferenceRequestDate());
        assertEquals(GatewayDownstreamService.INIPEC, item.getRegistry());
        assertEquals(nextRegistry, item.getNextRegistry());
        assertEquals(RequestStatusEnum.NOT_WORKED, item.getStatus());
        assertEquals("INIPEC#NOT_WORKED", item.getRegistryStatus());
        assertNull(item.getResultPayload());
        verifyNoInteractions(infoCamereService);
    }

    @Test
    void submitUsesResolvedRegistryWhenPayloadRegistryIsNull() {
        var payload = PnAddressGatewayEvent.Payload.builder()
                .correlationId("test-correlation-id")
                .taxId("12345678901")
                .referenceRequestDate(Date.from(REFERENCE_DATE))
                .domicileType(DomicileType.DIGITAL.name())
                .recipientType(RecipientType.PG.name())
                .pnNationalRegistriesCxId("test-client-id")
                .build();
        var itemCaptor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        when(config.isEnableOldInipecFlow()).thenReturn(false);
        when(requestsRepository.putRequest(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0, NationalRegistriesRequest.class)));

        StepVerifier.create(addressRegistry.submit(payload, GatewayDownstreamService.INAD))
                .verifyComplete();

        verify(requestsRepository).putRequest(itemCaptor.capture());
        assertEquals(GatewayDownstreamService.INIPEC, itemCaptor.getValue().getRegistry());
        assertEquals("INIPEC#NOT_WORKED", itemCaptor.getValue().getRegistryStatus());
    }

    @Test
    void submitPropagatesInfoCamereFailureWithoutPersisting() {
        var failure = new IllegalStateException("Batch creation failed");
        when(config.isEnableOldInipecFlow()).thenReturn(true);
        when(infoCamereService.createBatchRequestByCf(any(), any(), any(), any(), any()))
                .thenReturn(Mono.error(failure));

        StepVerifier.create(addressRegistry.submit(payload(), null))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verifyNoInteractions(requestsRepository);
    }

    @Test
    void submitPropagatesRepositoryFailureWithoutCreatingInfoCamereBatch() {
        var failure = new IllegalStateException("Request persistence failed");
        when(config.isEnableOldInipecFlow()).thenReturn(false);
        when(requestsRepository.putRequest(any())).thenReturn(Mono.error(failure));

        StepVerifier.create(addressRegistry.submit(payload(), null))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verifyNoInteractions(infoCamereService);
    }

    private static PnAddressGatewayEvent.Payload payload() {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("test-correlation-id")
                .taxId("12345678901")
                .referenceRequestDate(Date.from(REFERENCE_DATE))
                .domicileType(DomicileType.DIGITAL.name())
                .recipientType(RecipientType.PG.name())
                .pnNationalRegistriesCxId("test-client-id")
                .registry(GatewayDownstreamService.INIPEC)
                .build();
    }
}
