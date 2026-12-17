package it.pagopa.pn.national.registries.rest;

import it.pagopa.pn.commons.utils.MDCUtils;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.api.AddressAnprApi;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPRRequestBodyDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.service.AnprAddressRegistry;
import it.pagopa.pn.national.registries.utils.RequestIdUtils;
import it.pagopa.pn.national.registries.utils.ValidateTaxIdUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static it.pagopa.pn.national.registries.constant.ProcessStatus.PROCESS_NAME_ANPR_ADDRESS;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.isAnprAddressNotFound;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfWithAddressMetric;

@RestController
@lombok.CustomLog
@RequiredArgsConstructor
public class AnprController implements AddressAnprApi {

    private final AnprAddressRegistry anprAddressRegistry;
    private final ValidateTaxIdUtils validateTaxIdUtils;

    /**
     * POST /national-registries-private/anpr/address : Il servizio viene invocato per ottenere la residenza presente in ANPR per un cittadino, alla data di riferimento della richiesta
     * Il servizio viene invocato per ottenere la residenza presente in ANPR per un cittadino, alla data di riferimento della richiesta
     *
     * @param getAddressANPRRequestBodyDto Il servizio viene invocato per ottenere la residenza presente in ANPR per un cittadino, alla data di riferimento della richiesta (required)
     * @return OK (status code 200)
     *         or Caso d&#39;uso invalido (status code 400)
     *         or Caso d&#39;uso non trovato (status code 404)
     *         or Internal server error (status code 500)
     */
    @Override
    public Mono<ResponseEntity<GetAddressANPROKDto>> addressANPR(Mono<GetAddressANPRRequestBodyDto> getAddressANPRRequestBodyDto, final ServerWebExchange exchange) {
        return getAddressANPRRequestBodyDto
                .flatMap(requestBody -> {
                    validateTaxIdUtils.validateTaxId(requestBody.getFilter().getTaxId(), PROCESS_NAME_ANPR_ADDRESS, false);
                    RequestIdUtils.putRequestIdToMDCAndExchangeResponseHeader(requestBody.getFilter().getCorrelationId(), exchange);
                    var response = anprAddressRegistry.getAddressANPR(requestBody)
                            .doOnNext(getAddressANPROKDto -> {
                                logCfRequestedMetric(null, GatewayDownstreamService.ANPR, 1);
                                if(!CollectionUtils.isEmpty(getAddressANPROKDto.getResidentialAddresses())){
                                    logCfWithAddressMetric(
                                            null,
                                            GatewayDownstreamService.ANPR,
                                            RecipientType.PF,
                                            null
                                    );
                                }
                            })
                            .doOnError(isAnprAddressNotFound, e -> logCfRequestedMetric(null, GatewayDownstreamService.ANPR, 1))
                            .map(ResponseEntity::ok);
                    return MDCUtils.addMDCToContextAndExecute(response);
                });
    }
}
