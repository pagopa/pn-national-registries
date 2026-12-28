
package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.Charset;
import java.util.Date;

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
    private PhysicalAddressService physicalAddressService;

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
        PhysicalAddressesRequestBodyDto request = new PhysicalAddressesRequestBodyDto();
        request.setCorrelationId(C_ID);
        request.setReferenceRequestDate(new Date());

        PhysicalAddressesResponseDto expected = new PhysicalAddressesResponseDto();
        expected.setCorrelationId(C_ID);

        when(physicalAddressService.retrieveSyncPhysicalAddresses(request)).thenReturn(Mono.just(expected));

        StepVerifier.create(gatewayService.retrieveSyncPhysicalAddresses(request))
                .expectNext(expected)
                .verifyComplete();

        verify(physicalAddressService).retrieveSyncPhysicalAddresses(request);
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

        verifyNoInteractions(sqsService, physicalAddressService);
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
