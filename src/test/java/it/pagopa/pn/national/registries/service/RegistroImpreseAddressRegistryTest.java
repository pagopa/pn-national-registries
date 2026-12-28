
package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressRegistroImpreseOKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Date;
import java.util.stream.Stream;

import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.ERROR;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INIPEC;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.REGISTRO_IMPRESE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RegistroImpreseAddressRegistryTest {

    private static final String TAX_ID = "12345678901";
    private static final String CORRELATION_ID = "correlation-id";
    private static final String CLIENT_ID = "client-id";

    @Mock
    private InfoCamereClient infoCamereClient;
    @Mock
    private NationalRegistriesRequestsRepository repository;
    @Mock
    private NationalRegistriesConfig config;
    @Mock
    private AddressRegistryUtils addressRegistryUtils;

    private RegistroImpreseAddressRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new RegistroImpreseAddressRegistry(infoCamereClient, repository, config, addressRegistryUtils);
    }

    private NationalRegistriesRequest entity() {
        NationalRegistriesRequest entity = new NationalRegistriesRequest();
        entity.setClientId(CLIENT_ID);
        entity.setCorrelationId(CORRELATION_ID);
        entity.setNextRegistry(null);
        return entity;
    }

    private PnAddressGatewayEvent.Payload payload() {
        return PnAddressGatewayEvent.Payload.builder()
                .taxId(TAX_ID)
                .correlationId(CORRELATION_ID)
                .pnNationalRegistriesCxId(CLIENT_ID)
                .recipientType("PG")
                .domicileType("PHYSICAL")
                .referenceRequestDate(new Date())
                .build();
    }

    private AddressRegistroImprese addressResponse(boolean hasAddress) {
        AddressRegistroImprese response = new AddressRegistroImprese();
        response.setCf(TAX_ID);
        if (hasAddress) {
            LegalAddress address = new LegalAddress();
            address.setToponimo("Via");
            address.setVia("Roma");
            address.setnCivico("10");
            address.setComune("Milano");
            address.setProvincia("MI");
            address.setCap("20100");
            address.setStato("IT");
            response.setIndirizzoLocalizzazione(address);
        }
        return response;
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> addressScenarios() {
        return Stream.of(
                org.junit.jupiter.params.provider.Arguments.of(true, null),
                org.junit.jupiter.params.provider.Arguments.of(true, INIPEC),
                org.junit.jupiter.params.provider.Arguments.of(false, null),
                org.junit.jupiter.params.provider.Arguments.of(false, INIPEC)
        );
    }

    @Test
    void shouldReturnCorrectRegistryAndAddressType() {
        assertEquals(REGISTRO_IMPRESE, registry.registry());
        assertEquals(DomicileType.PHYSICAL, registry.addressType());
    }

    @ParameterizedTest
    @MethodSource("addressScenarios")
    void setsResultPayloadAccordingToAddressAndNextRegistry(boolean hasAddress, GatewayDownstreamService nextRegistry) {

        var response = addressResponse(hasAddress);
        var codeSqsDto = new CodeSqsDto();

        when(config.getBatchRequestTtl()).thenReturn(3600);
        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.just(response));
        when(addressRegistryUtils.convertToString(response)).thenReturn("original-response");
        when(addressRegistryUtils.toCodeSqsDto(
                eq(CORRELATION_ID), eq(REGISTRO_IMPRESE), eq(DomicileType.PHYSICAL),
                nullable(PhysicalAddressDto.class), isNull())).thenReturn(codeSqsDto);
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload(), nextRegistry))
                .verifyComplete();

        verify(repository).putRequest(argThat(entity ->
                entity.getStatus() == WORKED
                        && "original-response".equals(entity.getOriginalResponse())
                        && entity.getRegistry() == REGISTRO_IMPRESE
                        && entity.getNextRegistry() == nextRegistry
        ));

        verify(addressRegistryUtils).toCodeSqsDto(
                eq(CORRELATION_ID), eq(REGISTRO_IMPRESE), eq(DomicileType.PHYSICAL),
                hasAddress ? argThat(address -> address != null && "Via Roma 10".equals(address.getAddress())) : isNull(),
                isNull());

        verify(addressRegistryUtils).processGatewayResponse(eq(CORRELATION_ID), any(NationalRegistriesRequest.class), eq(PG), same(codeSqsDto));
    }

    @Test
    void persistsErrorWhenInfoCamereReturnsBadRequest() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.error(
                WebClientResponseException.create(400, "Bad Request", null, null, null)));

        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload(), null)).verifyComplete();

        verify(repository).putRequest(argThat(entity ->
                entity.getStatus() == ERROR
                        && entity.getResultPayload() == null
                        && entity.getRegistry() == REGISTRO_IMPRESE
        ));
        verify(addressRegistryUtils, never()).processGatewayResponse(anyString(), any(), any(), any());
    }

    @Test
    void propagatesServerErrorWithoutPersisting() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        var failure = WebClientResponseException.create(500, "Internal Server Error", null, null, null);

        when(infoCamereClient.getLegalAddress(TAX_ID))
                .thenReturn(Mono.error(failure));

        StepVerifier.create(registry.submit(payload(), null))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verifyNoInteractions(repository);
    }

    @Test
    void persistsWorkedWithoutPayloadWhenClientReturnsMonoEmpty() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.empty());
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload(), null))
                .verifyComplete();

        verify(repository).putRequest(argThat(entity ->
                entity.getStatus() == WORKED
                        && entity.getResultPayload() == null
        ));
        verify(addressRegistryUtils, never()).processGatewayResponse(anyString(), any(), any(), any());
    }

    @Test
    void retrieveAddressShouldReturnAddressAndSetOriginalResponse() {
        var response = addressResponse(true);
        var entity = entity();

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.just(response));
        when(addressRegistryUtils.convertToString(response)).thenReturn("original-response");

        StepVerifier.create(registry.retrieveAddress(TAX_ID, entity))
                .expectNext(response)
                .verifyComplete();

        assertEquals("original-response", entity.getOriginalResponse());
        verify(infoCamereClient).getLegalAddress(TAX_ID);
        verify(addressRegistryUtils).convertToString(response);
    }

    @Test
    void retrieveAddressShouldReturnEmptyWhenClientReturnsMonoEmpty() {
        var entity = entity();

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.empty());

        StepVerifier.create(registry.retrieveAddress(TAX_ID, entity))
                .verifyComplete();

        assertNull(entity.getOriginalResponse());
        verify(addressRegistryUtils, never()).convertToString(any());
    }

    @Test
    void retrieveAddressShouldPropagateClientError() {
        var failure = new RuntimeException("InfoCamere unavailable");

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.error(failure));

        StepVerifier.create(registry.retrieveAddress(TAX_ID, entity()))
                .expectErrorMatches(error -> error == failure)
                .verify();

        verify(addressRegistryUtils, never()).convertToString(any());
    }

    @Test
    void convertToGetResponseShouldMapAllAddressFields() {
        var response = addressResponse(true);

        GetAddressRegistroImpreseOKDto result = registry.convertToGetResponse(response);

        assertEquals(TAX_ID, result.getTaxId());
        assertNotNull(result.getDateTimeExtraction());
        assertNotNull(result.getProfessionalAddress());
        assertEquals("Via Roma 10", result.getProfessionalAddress().getAddress());
        assertEquals("Milano", result.getProfessionalAddress().getMunicipality());
        assertEquals("MI", result.getProfessionalAddress().getProvince());
        assertEquals("20100", result.getProfessionalAddress().getZip());
        assertEquals("Roma", result.getProfessionalAddress().getDescription());
        assertEquals("IT", result.getProfessionalAddress().getStato());
    }

    @Test
    void convertToGetResponseShouldHandleMissingLegalAddress() {
        var response = addressResponse(false);

        GetAddressRegistroImpreseOKDto result = registry.convertToGetResponse(response);

        assertEquals(TAX_ID, result.getTaxId());
        assertNotNull(result.getDateTimeExtraction());
        assertNotNull(result.getProfessionalAddress());
        assertNull(result.getProfessionalAddress().getAddress());
    }

    @Test
    void convertRegImprResponseToInternalRecipientAddressShouldMapAllFields() {
        var response = addressResponse(true);

        PhysicalAddressResponseDto result = RegistroImpreseAddressRegistry
                .convertRegImprResponseToInternalRecipientAddress(response, CORRELATION_ID, 1);

        assertEquals(1, result.getRecIndex());
        assertEquals(REGISTRO_IMPRESE.name(), result.getRegistry());
        assertNotNull(result.getPhysicalAddress());
        assertEquals("Via Roma 10", result.getPhysicalAddress().getAddress());
        assertEquals("Milano", result.getPhysicalAddress().getMunicipality());
        assertEquals("MI", result.getPhysicalAddress().getProvince());
        assertEquals("20100", result.getPhysicalAddress().getZip());
        assertEquals("IT", result.getPhysicalAddress().getForeignState());
    }

    @Test
    void convertRegImprResponseToInternalRecipientAddressShouldHandleNullResponse() {
        PhysicalAddressResponseDto result = RegistroImpreseAddressRegistry
                .convertRegImprResponseToInternalRecipientAddress(null, CORRELATION_ID, 1);

        assertEquals(1, result.getRecIndex());
        assertEquals(REGISTRO_IMPRESE.name(), result.getRegistry());
        assertNull(result.getPhysicalAddress());
    }

    @Test
    void convertRegImprResponseToInternalRecipientAddressShouldHandleMissingLegalAddress() {
        PhysicalAddressResponseDto result = RegistroImpreseAddressRegistry
                .convertRegImprResponseToInternalRecipientAddress(addressResponse(false), CORRELATION_ID, 2);

        assertEquals(2, result.getRecIndex());
        assertEquals(REGISTRO_IMPRESE.name(), result.getRegistry());
        assertNull(result.getPhysicalAddress());
    }

    @Test
    void convertRegImprResponseToInternalRecipientAddressShouldHandlePartialAddress() {
        var response = new AddressRegistroImprese();
        var address = new LegalAddress();
        address.setVia("Roma");
        response.setIndirizzoLocalizzazione(address);

        PhysicalAddressResponseDto result = RegistroImpreseAddressRegistry
                .convertRegImprResponseToInternalRecipientAddress(response, CORRELATION_ID, 3);

        assertNotNull(result.getPhysicalAddress());
        assertEquals("Roma", result.getPhysicalAddress().getAddress());
        assertNull(result.getPhysicalAddress().getProvince());
    }

    @Test
    void convertRegImprResponseToInternalRecipientAddressShouldHandleEmptyAddress() {
        var response = new AddressRegistroImprese();
        response.setIndirizzoLocalizzazione(new LegalAddress());

        PhysicalAddressResponseDto result = RegistroImpreseAddressRegistry
                .convertRegImprResponseToInternalRecipientAddress(response, CORRELATION_ID, 4);

        assertNotNull(result.getPhysicalAddress());
        assertEquals("", result.getPhysicalAddress().getAddress());
    }
}
