package it.pagopa.pn.national.registries.utils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.DigitalAddressException;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.inipec.DigitalAddress;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.DomicileType.DIGITAL;
import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@Component
@RequiredArgsConstructor
@Slf4j
public class AddressRegistryUtils {

    private final GatewayUtils gatewayUtils;
    private final ObjectMapper mapper;

    public static boolean shouldSetResultPayload(boolean hasAddress, NationalRegistriesRequest entity) {
        return hasAddress || entity.getNextRegistry() == null;
    }

    public static Mono<NationalRegistriesRequest> handleRegistryError(Throwable error, PnAddressGatewayEvent.Payload payload, GatewayDownstreamService registry, GatewayDownstreamService nextRegistry, Integer ttl) {
        if (error instanceof WebClientResponseException exception && exception.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()) {
            return Mono.just(constructNationalRegistriesRequest(payload, registry, nextRegistry, RequestStatusEnum.ERROR,ttl));
        }
        return Mono.error(error);
    }

    public void processGatewayResponse(String correlationId, NationalRegistriesRequest entity, RecipientType recipientType, CodeSqsDto codeSqsDto) {
        boolean hasPhysicalAddress = Objects.nonNull(codeSqsDto.getPhysicalAddress());
        boolean hasDigitalAddress = !CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress());
        if (hasPhysicalAddress) {
            logCfWithAddressMetric(correlationId, entity.getRegistry(),  recipientType, null);
        }
        if (hasDigitalAddress) {
            DigitalAddressRecipientType digitalAddressRecipientType = DigitalAddressRecipientType.fromValue(codeSqsDto.getDigitalAddress().getFirst().getRecipient());
            logCfWithAddressMetric(correlationId, entity.getRegistry(),  recipientType, digitalAddressRecipientType);
        }
        if ((hasPhysicalAddress || hasDigitalAddress) || Objects.isNull(entity.getNextRegistry())) {
            entity.setResultPayload(gatewayUtils.convertGatewayResponseToString(new GatewayResponse(codeSqsDto, entity.getClientId())));
        }
    }

    public <T> String convertToString(T object) {
        if (Objects.nonNull(object)) {
            try {
                return mapper.writeValueAsString(object);
            } catch (JsonProcessingException e) {
                throw new DigitalAddressException("can not convert DTO to String", e);
            }
        }
        return null;
    }

    public void logEServiceError(Throwable throwable, String message) {
        if (CheckExceptionUtils.isForLogLevelWarn(throwable)) {
            log.warn(message, throwable.getMessage(), throwable);
        } else {
            log.error(message, throwable.getMessage(), throwable);
        }
    }

    public String convertGatewayResponseToString(GatewayResponse gatewayResponse) {
        try {
            return mapper.writeValueAsString(gatewayResponse);
        } catch (JsonProcessingException e) {
            throw new DigitalAddressException("can not convert SQS DTO to String", e);
        }
    }

    public CodeSqsDto toCodeSqsDto(String correlationId, GatewayDownstreamService gatewayDownstreamService, DomicileType domicileType, PhysicalAddressDto physicalAddressDto, List<DigitalAddress> digitalAddresses) {
        CodeSqsDto codeSqsDto = newCodeSqsDto(correlationId, gatewayDownstreamService);
        if (PHYSICAL.equals(domicileType) && Objects.nonNull(physicalAddressDto)) {
            codeSqsDto.setPhysicalAddress(physicalAddressDto);
        } else if(DIGITAL.equals(domicileType) && !CollectionUtils.isEmpty(digitalAddresses)) {
            codeSqsDto.setDigitalAddress(digitalAddresses);
        }else {
            log.info("correlationId: {} - Address not found", correlationId);
        }
        codeSqsDto.setAddressType(domicileType.name());
        return codeSqsDto;
    }

    private static CodeSqsDto newCodeSqsDto(String correlationId, GatewayDownstreamService addressSourceEnum) {
        CodeSqsDto codeSqsDto = new CodeSqsDto();
        codeSqsDto.setCorrelationId(correlationId);
        codeSqsDto.setRegistry(addressSourceEnum.name());
        return codeSqsDto;
    }
}
