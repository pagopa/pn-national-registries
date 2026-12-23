package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static it.pagopa.pn.national.registries.constant.DomicileType.DIGITAL;
import static it.pagopa.pn.national.registries.constant.DomicileType.PHYSICAL;
import static it.pagopa.pn.national.registries.constant.RecipientType.PF;
import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesExceptionCodes.ERROR_CODE_INVALID_REGISTRY;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.*;

@Component
public class AddressWorkflowDefinition {

    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final Map<WorkflowKey, List<GatewayDownstreamService>> workflows;

    public AddressWorkflowDefinition(NationalRegistriesConfig nationalRegistriesConfig) {
        this.nationalRegistriesConfig = nationalRegistriesConfig;
        this.workflows = initializeWorkflows();
    }

    public GatewayDownstreamService first(DomicileType domicileType, RecipientType recipientType) {
        return retrieveWorkflow(domicileType, recipientType).getFirst();
    }

    public Optional<GatewayDownstreamService> next(DomicileType domicileType, RecipientType recipientType, GatewayDownstreamService current) {
        var steps = retrieveWorkflow(domicileType, recipientType);
        return steps.stream()
                .dropWhile(registry -> registry != current)
                .skip(1)
                .findFirst();
    }

    public void validateRegistry(DomicileType domicileType, RecipientType recipientType, GatewayDownstreamService registry) {
        List<GatewayDownstreamService> workflow = retrieveWorkflow(domicileType, recipientType);
        if (CollectionUtils.isEmpty(workflow) || !workflow.contains(registry)) {
            throw new PnInternalException(String.format("Registry %s is not valid for domicileType %s and recipientType %s", registry, domicileType, recipientType), 400, ERROR_CODE_INVALID_REGISTRY);
        }
    }

    private record WorkflowKey(DomicileType domicileType, RecipientType recipientType) {}

    private Map<WorkflowKey, List<GatewayDownstreamService>> initializeWorkflows() {
        return Map.of(
                new WorkflowKey(PHYSICAL, PF), List.of(ANPR),
                new WorkflowKey(PHYSICAL, PG), List.of(REGISTRO_IMPRESE),
                new WorkflowKey(DIGITAL, PG), List.of(IPA, INIPEC, INAD),
                new WorkflowKey(DIGITAL, PF), nationalRegistriesConfig.isEnablePfPecFallbackFlow()
                        ? List.of(INAD, INIPEC)
                        : List.of(INAD)
        );
    }

    private List<GatewayDownstreamService> retrieveWorkflow(DomicileType domicileType, RecipientType recipientType) {
        return workflows.get(new WorkflowKey(domicileType, recipientType));
    }
}