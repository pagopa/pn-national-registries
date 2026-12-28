package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.log.PnAuditLogEvent;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.GatewayError;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GatewayServiceTest {

    private static final String CF = "RSSMRA80A01H501U";
    private static final String C_ID = "correlationId";
    private static final String CX_ID = "clientId";

    @Mock
    private SqsService sqsService;

    @Mock
    private NationalRegistriesConfig nationalRegistriesConfig;

    @Mock
    private GatewayUtils gatewayUtils;

    @Mock
    private NationalRegistriesRequestsRepository nationalRegistriesRequestsRepository;

    @Mock
    private ValidateTaxIdUtils validateTaxIdUtils;

    @Mock
    private AnprAddressRegistry anprAddressRegistry;

    @Mock
    private RegistroImpreseAddressRegistry registroImpreseAddressRegistry;

    @Mock
    private PnAuditLogEvent auditLogEvent;

    @InjectMocks
    private GatewayService gatewayService;

    @Test
    void retrieveDigitalOrPhysicalAddressAsync_shouldPushMessageToInputQueue() {
        AddressRequestBodyDto request = newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum.PHYSICAL);

        when(nationalRegistriesConfig.isEnableCxIdValidation()).thenReturn(true);
        when(sqsService.pushToInputQueue(any(InternalCodeSqsDto.class)))
                .thenReturn(Mono.empty());

        StepVerifier.create(gatewayService.retrieveDigitalOrPhysicalAddressAsync("PF", CX_ID, request))
                .assertNext(result -> assertEquals(C_ID, result.getCorrelationId()))
                .verifyComplete();

        verify(sqsService).pushToInputQueue(
                argThat(message ->
                        CF.equals(message.getTaxId())
                                && C_ID.equals(message.getCorrelationId())
                                && "PF".equals(message.getRecipientType())
                                && AddressRequestBodyFilterDto.DomicileTypeEnum.PHYSICAL.getValue().equals(message.getDomicileType())
                                && CX_ID.equals(message.getPnNationalRegistriesCxId())
                )
        );
    }

    @Test
    void retrieveDigitalOrPhysicalAddressAsync_shouldThrowWhenCxIdIsRequiredAndNull() {
        AddressRequestBodyDto request = newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum.PHYSICAL);
        when(nationalRegistriesConfig.isEnableCxIdValidation()).thenReturn(true);

        PnNationalRegistriesException exception = assertThrows(
                PnNationalRegistriesException.class,
                () -> gatewayService.retrieveDigitalOrPhysicalAddressAsync("PF", null, request)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(sqsService);
    }

    @Test
    void retrieveDigitalOrPhysicalAddressAsync_shouldAllowNullCxIdWhenValidationIsDisabled() {
        AddressRequestBodyDto request = newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum.DIGITAL);

        when(nationalRegistriesConfig.isEnableCxIdValidation()).thenReturn(false);
        when(sqsService.pushToInputQueue(any(InternalCodeSqsDto.class)))
                .thenReturn(Mono.empty());

        StepVerifier.create(gatewayService.retrieveDigitalOrPhysicalAddressAsync("PG", null, request))
                .assertNext(result -> assertEquals(C_ID, result.getCorrelationId()))
                .verifyComplete();

        verify(sqsService).pushToInputQueue(
                argThat(message ->
                        CF.equals(message.getTaxId())
                                && C_ID.equals(message.getCorrelationId())
                                && "PG".equals(message.getRecipientType())
                                && AddressRequestBodyFilterDto.DomicileTypeEnum.DIGITAL.getValue().equals(message.getDomicileType())
                                && message.getPnNationalRegistriesCxId() == null
                )
        );
    }

    @Test
    void handleExceptionAndSendToDlq_shouldSendBadRequestToDlq() {
        PnNationalRegistriesException exception = new PnNationalRegistriesException(
                "bad request",
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                null,
                null,
                Charset.defaultCharset(),
                null
        );

        InternalCodeSqsDto message = InternalCodeSqsDto.builder()
                .taxId(CF)
                .correlationId(C_ID)
                .pnNationalRegistriesCxId(CX_ID)
                .build();

        when(sqsService.pushToInputDlqQueue(message)).thenReturn(Mono.empty());

        StepVerifier.create(gatewayService.handleExceptionAndSendToDlq(exception, message))
                .verifyComplete();

        verify(sqsService).pushToInputDlqQueue(message);
    }

    @Test
    void retrieveSyncPhysicalAddresses_shouldDelegateToPhysicalAddressService() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PF");
        GetAddressANPROKDto response = new GetAddressANPROKDto();
        ResidentialAddressDto address = new ResidentialAddressDto();
        address.setAddress("Via Roma 1");
        response.setResidentialAddresses(List.of(address));
        mockAuditSuccess();
        when(anprAddressRegistry.retrieveAddress(eq(CF), eq(C_ID), eq(request.getReferenceRequestDate()), any(NationalRegistriesRequest.class)))
                .thenReturn(Mono.just(response));
        when(nationalRegistriesRequestsRepository.putRequest(any(NationalRegistriesRequest.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(gatewayService.retrieveSyncPhysicalAddresses(request))
                .assertNext(result -> {
                    assertEquals(C_ID, result.getCorrelationId());
                    assertEquals(1, result.getAddresses().size());
                    assertEquals(GatewayDownstreamService.ANPR.name(), result.getAddresses().getFirst().getRegistry());
                    assertEquals("Via Roma 1", result.getAddresses().getFirst().getPhysicalAddress().getAddress());
                })
                .verifyComplete();

        verify(anprAddressRegistry).retrieveAddress(eq(CF), eq(C_ID), eq(request.getReferenceRequestDate()), any(NationalRegistriesRequest.class));
        verify(nationalRegistriesRequestsRepository).putRequest(any(NationalRegistriesRequest.class));
        verifyNoInteractions(registroImpreseAddressRegistry);
    }

    @Test
    void retrieveSyncPhysicalAddresses_shouldRetrievePgFromRegistroImprese() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PG");
        AddressRegistroImprese response = new AddressRegistroImprese();
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setToponimo("Via");
        legalAddress.setVia("Milano");
        legalAddress.setnCivico("10");
        response.setIndirizzoLocalizzazione(legalAddress);
        mockAuditSuccess();
        when(registroImpreseAddressRegistry.retrieveAddress(eq(CF), any(NationalRegistriesRequest.class)))
                .thenReturn(Mono.just(response));
        when(nationalRegistriesRequestsRepository.putRequest(any(NationalRegistriesRequest.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .assertNext(result -> {
                    assertEquals(C_ID, result.getCorrelationId());
                    assertEquals(1, result.getAddresses().size());
                    assertEquals(GatewayDownstreamService.REGISTRO_IMPRESE.name(), result.getAddresses().getFirst().getRegistry());
                    assertEquals("Via Milano 10", result.getAddresses().getFirst().getPhysicalAddress().getAddress());
                })
                .verifyComplete();

        verify(registroImpreseAddressRegistry).retrieveAddress(eq(CF), any(NationalRegistriesRequest.class));
        verify(nationalRegistriesRequestsRepository).putRequest(any(NationalRegistriesRequest.class));
        verifyNoInteractions(anprAddressRegistry);
    }

    @Test
    void retrievePhysicalAddresses_shouldRejectEmptyAddresses() {
        PhysicalAddressesRequestBodyDto request = new PhysicalAddressesRequestBodyDto();
        request.setCorrelationId(C_ID);
        request.setAddresses(List.of());

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .expectErrorMatches(error -> error instanceof PnNationalRegistriesException exception && exception.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();

        verifyNoInteractions(anprAddressRegistry, registroImpreseAddressRegistry, nationalRegistriesRequestsRepository);
    }

    @Test
    void retrievePhysicalAddresses_shouldRejectNullAddressElements() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PF");
        request.setAddresses(Arrays.asList((RecipientAddressRequestBodyDto) null));

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .expectError(PnNationalRegistriesException.class)
                .verify();

        verifyNoInteractions(anprAddressRegistry, registroImpreseAddressRegistry);
    }

    @Test
    void retrievePhysicalAddresses_shouldReturnEmptyPhysicalAddressWhenAnprReturnsNotFound() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PF");
        PnNationalRegistriesException exception = new PnNationalRegistriesException("not found", 404, "Not Found", null,
                "{\"codiceErroreAnomalia\":\"EN122\"}".getBytes(Charset.defaultCharset()), Charset.defaultCharset(), null);
        mockAuditSuccess();
        when(anprAddressRegistry.retrieveAddress(eq(CF), eq(C_ID), any(Date.class), any(NationalRegistriesRequest.class)))
                .thenReturn(Mono.error(exception));
        when(anprAddressRegistry.isAnprAddressNotFound(exception)).thenReturn(true);

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .assertNext(result -> {
                    assertEquals(1, result.getAddresses().size());
                    assertEquals(GatewayDownstreamService.ANPR.name(), result.getAddresses().getFirst().getRegistry());
                    assertNull(result.getAddresses().getFirst().getPhysicalAddress());
                })
                .verifyComplete();

        verifyNoInteractions(nationalRegistriesRequestsRepository);
    }

    @Test
    void retrievePhysicalAddresses_shouldHandleAnprError() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PF");
        RuntimeException exception = new RuntimeException("ANPR unavailable");
        mockAuditFailure();
        when(anprAddressRegistry.retrieveAddress(eq(CF), eq(C_ID), any(Date.class), any(NationalRegistriesRequest.class)))
                .thenReturn(Mono.error(exception));

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .assertNext(result -> {
                    PhysicalAddressResponseDto address = result.getAddresses().getFirst();
                    assertEquals(GatewayDownstreamService.ANPR.name(), address.getRegistry());
                    assertEquals(GatewayError.DOWNSTREAM_REQUEST_ERROR.name(), address.getError());
                    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), address.getErrorStatus());
                })
                .verifyComplete();
    }

    @Test
    void retrievePhysicalAddresses_shouldHandleRegistroImpreseError() {
        PhysicalAddressesRequestBodyDto request = newPhysicalAddressesRequest("PG");
        RuntimeException exception = new RuntimeException("Registro Imprese unavailable");
        mockAuditFailure();
        when(registroImpreseAddressRegistry.retrieveAddress(eq(CF), any(NationalRegistriesRequest.class)))
                .thenReturn(Mono.error(exception));

        StepVerifier.create(gatewayService.retrievePhysicalAddresses(request))
                .assertNext(result -> {
                    PhysicalAddressResponseDto address = result.getAddresses().getFirst();
                    assertEquals(GatewayDownstreamService.REGISTRO_IMPRESE.name(), address.getRegistry());
                    assertEquals(GatewayError.DOWNSTREAM_REQUEST_ERROR.name(), address.getError());
                    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), address.getErrorStatus());
                })
                .verifyComplete();
    }

    @Test
    void handleException_shouldMapTooManyRequests() {
        PnNationalRegistriesException exception = new PnNationalRegistriesException("too many requests", 429, "Too Many Requests",
                null, null, Charset.defaultCharset(), null);
        PhysicalAddressResponseDto response = gatewayService.handleException(exception, 3, GatewayDownstreamService.ANPR);

        assertEquals(3, response.getRecIndex());
        assertEquals(GatewayDownstreamService.ANPR.name(), response.getRegistry());
        assertEquals(GatewayError.DOWNSTREAM_TOO_MANY_REQUESTS.name(), response.getError());
        assertEquals(429, response.getErrorStatus());
    }

    @Test
    void handleException_shouldMapOtherHttpStatus() {
        PnNationalRegistriesException exception = new PnNationalRegistriesException("bad request", 400, "Bad Request",
                null, null, Charset.defaultCharset(), null);
        PhysicalAddressResponseDto response = gatewayService.handleException(exception, 2, GatewayDownstreamService.REGISTRO_IMPRESE);

        assertEquals(2, response.getRecIndex());
        assertEquals(GatewayDownstreamService.REGISTRO_IMPRESE.name(), response.getRegistry());
        assertEquals(GatewayError.DOWNSTREAM_REQUEST_ERROR.name(), response.getError());
        assertEquals(400, response.getErrorStatus());
    }

    @Test
    void handleException_shouldMapGenericException() {
        PhysicalAddressResponseDto response = gatewayService.handleException(new RuntimeException("error"), 1, GatewayDownstreamService.ANPR);
        assertEquals(GatewayError.DOWNSTREAM_REQUEST_ERROR.name(), response.getError());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), response.getErrorStatus());
    }

    @Test
    void mapToAddressesOKDto_shouldReturnCorrelationId() {
        AddressOKDto result = GatewayService.mapToAddressesOKDto(C_ID);
        assertEquals(C_ID, result.getCorrelationId());
    }

    @Test
    void handleExceptionAndSendToDlq_shouldPropagateErrorWhenNotEligible() {
        PnNationalRegistriesException exception = new PnNationalRegistriesException(
                "server error", HttpStatus.INTERNAL_SERVER_ERROR.value(), HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
                null, null, Charset.defaultCharset(), null);
        InternalCodeSqsDto message = InternalCodeSqsDto.builder().taxId(CF).correlationId(C_ID).pnNationalRegistriesCxId(CX_ID).build();

        StepVerifier.create(gatewayService.handleExceptionAndSendToDlq(exception, message))
                .expectErrorMatches(error -> error == exception)
                .verify();

        verifyNoInteractions(sqsService);
    }

    @Test
    void handleExceptionAndSendToDlq_shouldPropagateGenericException() {
        RuntimeException exception = new RuntimeException("generic");
        InternalCodeSqsDto message = InternalCodeSqsDto.builder().taxId(CF).correlationId(C_ID).pnNationalRegistriesCxId(CX_ID).build();

        StepVerifier.create(gatewayService.handleExceptionAndSendToDlq(exception, message))
                .expectErrorMatches(error -> error == exception)
                .verify();

        verifyNoInteractions(sqsService);
    }

    @Test
    void handleExceptionAndSendToDlq_shouldSendTooManyRequestsToDlq() {
        PnNationalRegistriesException exception = new PnNationalRegistriesException(
                "too many requests", HttpStatus.TOO_MANY_REQUESTS.value(), HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                null, null, Charset.defaultCharset(), null);
        InternalCodeSqsDto message = InternalCodeSqsDto.builder().taxId(CF).correlationId(C_ID).pnNationalRegistriesCxId(CX_ID).build();
        when(sqsService.pushToInputDlqQueue(message)).thenReturn(Mono.empty());

        StepVerifier.create(gatewayService.handleExceptionAndSendToDlq(exception, message))
                .verifyComplete();

        verify(sqsService).pushToInputDlqQueue(message);
    }

    @Test
    void retrieveDigitalOrPhysicalAddressAsync_shouldAcceptNonNullCxIdWhenValidationIsDisabled() {
        AddressRequestBodyDto request = newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum.DIGITAL);

        when(nationalRegistriesConfig.isEnableCxIdValidation()).thenReturn(false);
        when(sqsService.pushToInputQueue(any(InternalCodeSqsDto.class)))
                .thenReturn(Mono.empty());

        StepVerifier.create(gatewayService.retrieveDigitalOrPhysicalAddressAsync("PG", CX_ID, request))
                .assertNext(result -> assertEquals(C_ID, result.getCorrelationId()))
                .verifyComplete();
    }

    /**
     * N01 - client obbligatorio: anche un clientId assente deve fallire prima di qualsiasi side effect.
     */
    @Test
    void retrieveDigitalOrPhysicalAddressAsync_missingClientId_shouldNotQueueOrPersistAnything() {
        AddressRequestBodyDto request = newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum.DIGITAL);
        when(nationalRegistriesConfig.isEnableCxIdValidation()).thenReturn(true);

        StepVerifier.create(Mono.defer(() -> gatewayService.retrieveDigitalOrPhysicalAddressAsync("PF", null, request)))
                .expectError(PnNationalRegistriesException.class)
                .verify();

        verifyNoInteractions(sqsService, nationalRegistriesRequestsRepository, anprAddressRegistry, registroImpreseAddressRegistry);
    }

    private void mockAuditSuccess() {
        when(gatewayUtils.buildAndPrintRequestAuditLog(anyInt(), eq(C_ID), any(GatewayDownstreamService.class)))
                .thenReturn(auditLogEvent);
        when(auditLogEvent.generateSuccess(anyString(), any(Object[].class))).thenReturn(auditLogEvent);
    }

    private void mockAuditFailure() {
        when(gatewayUtils.buildAndPrintRequestAuditLog(anyInt(), eq(C_ID), any(GatewayDownstreamService.class)))
                .thenReturn(auditLogEvent);
        when(auditLogEvent.generateFailure(anyString(), any(Object[].class))).thenReturn(auditLogEvent);
    }

    private PhysicalAddressesRequestBodyDto newPhysicalAddressesRequest(String recipientType) {
        RecipientAddressRequestBodyDto address = new RecipientAddressRequestBodyDto();
        address.setTaxId(CF);
        address.setRecIndex(0);
        address.setRecipientType(RecipientAddressRequestBodyDto.RecipientTypeEnum.valueOf(recipientType));
        PhysicalAddressesRequestBodyDto request = new PhysicalAddressesRequestBodyDto();
        request.setCorrelationId(C_ID);
        request.setReferenceRequestDate(new Date());
        request.setAddresses(List.of(address));
        return request;
    }

    private AddressRequestBodyDto newAddressRequestBodyDto(AddressRequestBodyFilterDto.DomicileTypeEnum domicileType) {
        AddressRequestBodyFilterDto filter = new AddressRequestBodyFilterDto();
        filter.setTaxId(CF);
        filter.setCorrelationId(C_ID);
        filter.setDomicileType(domicileType);
        filter.setReferenceRequestDate(new Date());

        AddressRequestBodyDto request = new AddressRequestBodyDto();
        request.setFilter(filter);
        return request;
    }
}
