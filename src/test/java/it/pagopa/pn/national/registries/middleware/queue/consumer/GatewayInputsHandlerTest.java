package it.pagopa.pn.national.registries.middleware.queue.consumer;

import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.service.AddressSearchOrchestrator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GatewayInputsHandlerTest {

    @Mock
    private AddressSearchOrchestrator addressSearchOrchestrator;

    private GatewayInputsHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GatewayInputsHandler(addressSearchOrchestrator);
    }

    @Test
    void messageIsDelegatedToGatewayService() {
        PnAddressGatewayEvent.Payload payload = payload();
        when(addressSearchOrchestrator.handleMessage(payload)).thenReturn(Mono.empty());

        assertDoesNotThrow(() -> handler.pnNationalRegistriesGatewayRequestConsumer(message(payload)));

        verify(addressSearchOrchestrator).handleMessage(payload);
    }

    @Test
    void emptyResultIsAccepted() {
        PnAddressGatewayEvent.Payload payload = payload();
        when(addressSearchOrchestrator.handleMessage(payload)).thenReturn(Mono.empty());

        assertDoesNotThrow(() -> handler.pnNationalRegistriesGatewayRequestConsumer(message(payload)));
    }

    @Test
    void serviceErrorIsPropagated() {
        PnAddressGatewayEvent.Payload payload = payload();
        when(addressSearchOrchestrator.handleMessage(payload)).thenReturn(Mono.error(new IllegalStateException("gateway failed")));
        Message<PnAddressGatewayEvent.Payload> message = message(payload);

        assertThrows(IllegalStateException.class, () -> handler.pnNationalRegistriesGatewayRequestConsumer(message));
    }


    private static PnAddressGatewayEvent.Payload payload() {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("correlation-id")
                .taxId("RSSMRA80A01H501U")
                .domicileType("PHYSICAL")
                .recipientType("PF")
                .pnNationalRegistriesCxId("cx-id")
                .build();
    }

    private static Message<PnAddressGatewayEvent.Payload> message(PnAddressGatewayEvent.Payload payload) {
        return MessageBuilder.withPayload(payload)
                .setHeader("aws_messageId", "message-id")
                .setHeader("X-Amzn-Trace-Id", "Root=1-trace")
                .build();
    }
}

