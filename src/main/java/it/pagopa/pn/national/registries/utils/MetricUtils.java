package it.pagopa.pn.national.registries.utils;

import it.pagopa.pn.commons.log.dto.metrics.Dimension;
import it.pagopa.pn.commons.log.dto.metrics.GeneralMetric;
import it.pagopa.pn.commons.log.dto.metrics.Metric;
import it.pagopa.pn.national.registries.constant.BatchStatus;
import it.pagopa.pn.national.registries.constant.BatchesStatusEnum;
import it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType;
import it.pagopa.pn.national.registries.constant.RecipientType;
import it.pagopa.pn.national.registries.entity.BatchPolling;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.metrics.DimensionName;
import it.pagopa.pn.national.registries.model.metrics.MetricName;
import it.pagopa.pn.national.registries.model.metrics.MetricUnit;
import it.pagopa.pn.national.registries.model.metrics.StatusDimension;
import lombok.CustomLog;
import org.springframework.util.CollectionUtils;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static it.pagopa.pn.national.registries.utils.GatewayUtils.retrieveRecipientType;

@CustomLog
public class MetricUtils {
    private static final String METRIC_NAMESPACE = "PN-NationalRegistries-Downstream";

    private static final String LOG_METRIC_MESSAGE = "Logging %s metrics for correlationId: %s - called EService: %s for recipientType: %s";


    private MetricUtils() {
    }

    public static Dimension generateDimension(DimensionName name, String value) {
        Dimension dimension = new Dimension();
        dimension.setName(name.getValue());
        dimension.setValue(value);
        return dimension;
    }

    public static GeneralMetric generateGeneralMetric(MetricName metricName, int metricValue) {
        return generateGeneralMetric(metricName, metricValue, null, null);
    }

    public static GeneralMetric generateGeneralMetric(MetricName metricName, int metricValue, List<Dimension> dimensions) {
        return generateGeneralMetric(metricName, metricValue, dimensions, null);
    }

    public static GeneralMetric generateGeneralMetric(MetricName metricName, int metricValue, List<Dimension> dimensions, MetricUnit unit) {
        GeneralMetric generalMetric = new GeneralMetric();
        generalMetric.setNamespace(METRIC_NAMESPACE);
        generalMetric.setMetrics(List.of(new Metric(metricName.getValue(), metricValue)));
        generalMetric.setDimensions(dimensions);
        generalMetric.setTimestamp(Instant.now().toEpochMilli());

        if (unit != null) {
            generalMetric.setUnit(unit.getValue());
        }

        return generalMetric;
    }

    public static void logCfRequestedMetric(String correlationId, GatewayDownstreamService registry, Integer count) {
        String logMessage = String.format("Logging CF_REQUESTED metrics for correlationId: %s - called EService: %s ", correlationId, registry);
        List<GeneralMetric> requestMetrics = new ArrayList<>();
        requestMetrics.add(
                generateGeneralMetric(
                        MetricName.CF_REQUESTED,
                        count,
                        List.of(generateDimension(DimensionName.REGISTRY, registry.name()))
                )
        );

        log.logMetric(requestMetrics, logMessage);
    }

    public static void logCfWithAddressMetric(String correlationId, GatewayDownstreamService registry, RecipientType recipientType, DigitalAddressRecipientType digitalAddressRecipientType) {
        String logMessage = String.format(LOG_METRIC_MESSAGE, MetricName.CF_WITH_ADDRESS, correlationId, registry, recipientType);
        List<GeneralMetric> requestMetrics = List.of(
                generateGeneralMetric(
                        MetricName.CF_WITH_ADDRESS,
                        1,
                        generateDimensionForCfWithAddress(registry, recipientType, digitalAddressRecipientType)));

        log.logMetric(requestMetrics, logMessage);
    }

    public static void logCfWithErrorMetric(String correlationId, GatewayDownstreamService registry, RecipientType recipientType) {
        String logMessage = String.format(LOG_METRIC_MESSAGE, MetricName.CF_WITH_ERROR, correlationId, registry, recipientType);
        List<GeneralMetric> requestMetrics = List.of(
                generateGeneralMetric(
                        MetricName.CF_WITH_ERROR,
                        1,
                        List.of(generateDimension(DimensionName.REGISTRY, registry.name()), generateDimension(DimensionName.NOTIFICATION_SCOPE, recipientType.name()))));

        log.logMetric(requestMetrics, logMessage);
    }

    private static List<Dimension> generateDimensionForCfWithAddress(GatewayDownstreamService registry, RecipientType recipientType, DigitalAddressRecipientType digitalAddressRecipientType) {
        List<Dimension> dimensions = new ArrayList<>();
        if(Objects.nonNull(registry)) {
            dimensions.add(generateDimension(DimensionName.REGISTRY, registry.name()));
        }
        if(Objects.nonNull(recipientType)) {
            dimensions.add(generateDimension(DimensionName.NOTIFICATION_SCOPE, recipientType.name()));
        }
        if (Objects.nonNull(digitalAddressRecipientType)) {
            dimensions.add(generateDimension(DimensionName.DIGITAL_ADDRESS_SCOPE, digitalAddressRecipientType.getValue()));
        }
        return dimensions;
    }

    public static void logBatchRequestMetrics(String batchId, Integer batchSize, boolean isError, GatewayDownstreamService registry) {
        StatusDimension status = isError ? StatusDimension.FAILURE : StatusDimension.OK;
        String logMessage = String.format("%s - Logging batch request metrics for batchId: %s - called EService and batch size is: %s with status: %s", registry, batchId, batchSize, status)
        ;
        List<GeneralMetric> requestMetrics = List.of(
                MetricUtils.generateGeneralMetric(
                        MetricName.BATCH_REQUEST_CREATION,
                        1,
                        List.of(MetricUtils.generateDimension(DimensionName.STATUS, status.name()),
                                MetricUtils.generateDimension(DimensionName.REGISTRY, registry.name()))
                ),
                MetricUtils.generateGeneralMetric(
                        MetricName.BATCH_SIZE,
                        batchSize,
                        List.of(MetricUtils.generateDimension(DimensionName.STATUS, status.name()),
                                MetricUtils.generateDimension(DimensionName.REGISTRY, registry.name()))
                )
        );

        log.logMetric(requestMetrics, logMessage);
    }

    public static void logLegacyInipecBatchEndingMetrics(BatchPolling polling, BatchStatus batchStatus) {
        StatusDimension status = batchStatus == BatchStatus.ERROR ? StatusDimension.FAILURE : StatusDimension.OK;
        Instant createdAtInstant = polling.getCreatedAt().toInstant(ZoneOffset.UTC);
        logBatchEndingMetrics(polling.getBatchId(),createdAtInstant.toEpochMilli(), status, GatewayDownstreamService.INIPEC);
    }

    public static void logBatchesEndingMetrics(String batchId, Instant createdAt, BatchesStatusEnum batchStatus, GatewayDownstreamService registry) {
        StatusDimension status = batchStatus == BatchesStatusEnum.ERROR ? StatusDimension.FAILURE : StatusDimension.OK;
        logBatchEndingMetrics(batchId, createdAt.toEpochMilli(), status, registry);
    }

    private static void logBatchEndingMetrics(String batchId, long epochMilli, StatusDimension status, GatewayDownstreamService registry) {
        long batchClosureDurationMillis = Instant.now().toEpochMilli() - epochMilli;
        int batchClosureDurationSeconds = (int) (batchClosureDurationMillis / 1000);

        List<GeneralMetric> batchEndingMetrics = List.of(
                MetricUtils.generateGeneralMetric(
                        MetricName.BATCH,
                        1,
                        List.of(MetricUtils.generateDimension(DimensionName.STATUS, status.name()),
                                MetricUtils.generateDimension(DimensionName.REGISTRY, registry.name()))
                ),
                MetricUtils.generateGeneralMetric(
                        MetricName.BATCH_CLOSURE_DURATION,
                        batchClosureDurationSeconds,
                        List.of(MetricUtils.generateDimension(DimensionName.STATUS, status.name()),
                                MetricUtils.generateDimension(DimensionName.REGISTRY, registry.name())),
                        MetricUnit.SECONDS
                )
        );

        log.logMetric(batchEndingMetrics, String.format("%s - Logging batch ending metrics for batchId: %s with status: %s", registry, batchId, status));
    }

    public static void logBatchCfRequestedMetric(String batchId, GatewayDownstreamService registry, Integer count) {
        String logMessage = "Logging CF_REQUESTED metrics for batchId: " + batchId + " - called EService:  " + registry;
        if (Objects.nonNull(count)) {
            List<GeneralMetric> requestMetrics = new ArrayList<>();
            requestMetrics.add(
                    generateGeneralMetric(
                            MetricName.CF_REQUESTED,
                            count,
                            List.of(generateDimension(DimensionName.REGISTRY, registry.name()))
                    )
            );
            log.logMetric(requestMetrics, logMessage);
        }
    }

    public static void logCfWithAddressMetricFromBatchRequest(CodeSqsDto codeSqsDto, String correlationId, String taxId, String recipientType, GatewayDownstreamService registry) {
        if(Objects.nonNull(codeSqsDto) && !CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress())){
            log.info("retrieved digital address from {} for correlationId: {}", registry, correlationId);
            RecipientType recipientTypeEnum = retrieveRecipientType(taxId, recipientType);
            DigitalAddressRecipientType digitalAddressRecipientType = DigitalAddressRecipientType.fromValue(codeSqsDto.getDigitalAddress().getFirst().getRecipient());
            logCfWithAddressMetric(correlationId, registry, recipientTypeEnum, digitalAddressRecipientType);
        }
    }
}
