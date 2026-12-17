package it.pagopa.pn.national.registries.repository;

import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.core.async.SdkPublisher;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncTable;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedAsyncClient;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.time.Instant;
import java.util.*;

import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.*;
import static it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesExceptionCodes.*;
import static it.pagopa.pn.national.registries.utils.GatewayUtils.formatInstant;

@Component
@Slf4j
public class NationalRegistriesRequestsRepositoryImpl implements NationalRegistriesRequestsRepository {

    private final DynamoDbAsyncTable<NationalRegistriesRequest> table;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final DynamoDbClient dynamoDbClient;

    public NationalRegistriesRequestsRepositoryImpl(DynamoDbEnhancedAsyncClient dynamoDbEnhancedAsyncClient, NationalRegistriesConfig nationalRegistriesConfig, DynamoDbClient dynamoDbClient) {
        this.nationalRegistriesConfig = nationalRegistriesConfig;
        this.dynamoDbClient = dynamoDbClient;
        this.table = dynamoDbEnhancedAsyncClient.table(nationalRegistriesConfig.getDao().getRequestsTableName(), TableSchema.fromClass(NationalRegistriesRequest.class));
    }

    @Override
    public Mono<NationalRegistriesRequest> putRequest(NationalRegistriesRequest nationalRegistriesRequest) {
        return Mono.fromFuture(() -> table.putItem(nationalRegistriesRequest))
                .thenReturn(nationalRegistriesRequest);
    }

    @Override
    public Mono<NationalRegistriesRequest> completeWithFallback(NationalRegistriesRequest source, NationalRegistriesRequest destination) {

        return Mono.fromCallable(() -> {
            String tableName = nationalRegistriesConfig.getDao().getRequestsTableName();

            Map<String, String> names = new HashMap<>();
            Map<String, AttributeValue> values = new HashMap<>();
            List<String> updates = new ArrayList<>();
            names.put("#nextRegistry", NationalRegistriesRequest.COL_NEXTREGISTRY);
            values.put(":nextRegistry", AttributeValue.builder().s(destination.getRegistry().name()).build());
            updates.add("#nextRegistry = :nextRegistry");

            addTtl(names, values, updates);

            if(StringUtils.hasText(source.getOriginalResponse())) {
                names.put("#originalResponse", NationalRegistriesRequest.COL_ORIGINALRESPONSE);
                values.put(":originalResponse", AttributeValue.builder().s(source.getOriginalResponse()).build());
                updates.add("#originalResponse = :originalResponse");
            }

            String conditionExpression = prepareStatusUpdate(WORKED, source.getRegistry(), names, values, updates);

            Update completeSource = Update.builder()
                    .tableName(tableName)
                    .key(Map.of(
                            NationalRegistriesRequest.COL_CORRELATION_ID,
                            AttributeValue.builder().s(source.getCorrelationId()).build(),
                            NationalRegistriesRequest.COL_CREATED_AT,
                            AttributeValue.builder().s(source.getCreatedAt().toString()).build()
                    ))
                    .conditionExpression(conditionExpression)
                    .updateExpression("SET " + String.join(", ", updates))
                    .expressionAttributeNames(names)
                    .expressionAttributeValues(values)
                    .build();

            Put putDestination = Put.builder()
                    .tableName(tableName)
                    .item(NationalRegistriesRequest.nationalRegistriesRequestToAttributeValueMap(destination))
                    .conditionExpression("attribute_not_exists(#pk)")
                    .expressionAttributeNames(Map.of(
                            "#pk", NationalRegistriesRequest.COL_CORRELATION_ID
                    ))
                    .build();

            dynamoDbClient.transactWriteItems(
                    TransactWriteItemsRequest.builder().transactItems(
                                    TransactWriteItem.builder().put(putDestination).build(),
                                    TransactWriteItem.builder().update(completeSource).build())
                            .build()
            );

            return destination;
        });
    }

    /**
     * Recupera le richieste, paginate, associate a uno specifico batchId per l'elaborazione nella fase di polling
     *
     */
    @Override
    public SdkPublisher<Page<NationalRegistriesRequest>> getRequestsBatchId(String batchId, RequestStatusEnum status) {
        Key key;
        if(Objects.isNull(status)) {
            key = Key.builder().partitionValue(batchId).build();
        }else{
            key = Key.builder().partitionValue(batchId).sortValue(status.name()).build();
        }

        QueryEnhancedRequest.Builder builder = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(key))
                .limit(nationalRegistriesConfig.getQueryLimit());

        return table.index(NationalRegistriesRequest.BATCH_ID_INDEX).query(builder.build());
    }

    /**
     * Recupera, in modo paginato, le richieste associate a uno specifico registro e uno stato,
     * ordinate per data di ricezione, disponibili per la raccolta in batch
     */
    @Override
    public SdkPublisher<Page<NationalRegistriesRequest>> getRequestsByRegistryStatus(GatewayDownstreamService registry, RequestStatusEnum status, int limit) {
        Instant now = Instant.now();
        String registryStatus = String.join("#", registry.name(), status.name());

        QueryEnhancedRequest.Builder builder = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.sortLessThan(Key.builder()
                        .partitionValue(registryStatus)
                        .sortValue(formatInstant(now))
                        .build()))
                .limit(limit);

        return table.index(NationalRegistriesRequest.REGISTRY_STATUS_ATTEMPT_AFTER_INDEX).query(builder.build());
    }

    /**
     * Aggiorna lo stato della richiesta a WORKING.
     * La transizione è consentita solo da NOT_WORKED.
     * Il batchId è obbligatorio.
     * Vengono aggiornati atomicamente:
     * - status
     * - registry
     * - registryStatus
     * - batchId
     * - updatedAt
     */
    @Override
    public Mono<NationalRegistriesRequest> updateStatusToWorking(String pk, String sk, String batchId, GatewayDownstreamService registry) {

        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> updates = new ArrayList<>();

        if (!StringUtils.hasText(batchId)) {
            log.error("BatchId is required to set status to WORKING, but it is null or empty");
            throw new PnInternalException("BatchId is required to set status to WORKING", 400, ERROR_CODE_NATIONAL_REGISTRIES_REQUIRED_BATCHID);
        }

        names.put("#batchId", NationalRegistriesRequest.COL_BATCH_ID);
        values.put(":batchId", AttributeValue.builder().s(batchId).build());
        updates.add("#batchId = :batchId");

        return updateStatus(pk, sk, WORKING, registry, names, values, updates);
    }

    /**
     * Aggiorna lo stato della richiesta a WORKED
     * La transizione è consentita solo da WORKING.
     * Il resultPayload è obbligatorio.
     * WORKED è uno stato finale, quindi viene aggiornato anche il TTL.
     */
    @Override
    public Mono<NationalRegistriesRequest> updateStatusToWorked(String pk, String sk, String resultPayload, String originalResponse, GatewayDownstreamService sourceRegistry, GatewayDownstreamService targetRegistry, boolean isFinalRegistry) {
        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> updates = new ArrayList<>();

        if (isFinalRegistry && !StringUtils.hasText(resultPayload)) {
            log.error("Result payload is required for final registry");
            throw new PnInternalException("Result payload is required for final registry", 400, ERROR_CODE_NATIONAL_REGISTRIES_REQUEST_RESULTPAYLOAD);
        }

        if (!isFinalRegistry && resultPayload != null) {
            log.error("Result payload must be null for non-final registry");
            throw new PnInternalException("Result payload must be null for non-final registry", 400, ERROR_CODE_NATIONAL_REGISTRIES_REQUEST_RESULTPAYLOAD);
        }

        if (isFinalRegistry) {
            names.put("#resultPayload", NationalRegistriesRequest.COL_RESULT_PAYLOAD);
            values.put(":resultPayload", AttributeValue.builder().s(resultPayload).build());
            updates.add("#resultPayload = :resultPayload");
        }else if(Objects.nonNull(targetRegistry)){
            names.put("#targetRegistry", NationalRegistriesRequest.COL_NEXTREGISTRY);
            values.put(":targetRegistry", AttributeValue.builder().s(targetRegistry.name()).build());
            updates.add("#targetRegistry = :targetRegistry");
        }

        if(StringUtils.hasText(originalResponse)){
            log.info("Updating originalResponse for request with pk: {}, sk: {}", pk, sk);
            names.put("#originalResponse", NationalRegistriesRequest.COL_ORIGINALRESPONSE);
            values.put(":originalResponse", AttributeValue.builder().s(originalResponse).build());
            updates.add("#originalResponse = :originalResponse");
        }

        addTtl(names, values, updates);

        return updateStatus(pk, sk, WORKED, sourceRegistry, names, values, updates);
    }

    /**
     * Aggiorna lo stato della richiesta a ERROR.
     * La transizione è consentita solo da WORKING.
     * ERROR è uno stato finale, quindi viene aggiornato anche il TTL.
     */
    @Override
    public Mono<NationalRegistriesRequest> updateStatusToError(String pk, String sk, GatewayDownstreamService registry, Integer retryCount) {

        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> updates = new ArrayList<>();
        if(Objects.nonNull(retryCount)){
            names.put("#retryCount", NationalRegistriesRequest.COL_RETRY_COUNT);
            values.put(":retryCount", AttributeValue.builder().n(String.valueOf(retryCount)).build());
            updates.add("#retryCount = :retryCount");
        }

        addTtl(names, values, updates);

        return updateStatus(pk, sk, ERROR, registry, names, values, updates);
    }

    /**
     * Reimposta lo stato della richiesta a NOT_WORKED
     * per consentire un nuovo tentativo di elaborazione.
     * La transizione consentita è:
     * WORKING -> NOT_WORKED
     * Contestualmente aggiorna il contatore dei retry.
     */
    @Override
    public Mono<NationalRegistriesRequest> resetStatusForRetry(String pk, String sk, Integer retry, Instant attemptAfter, GatewayDownstreamService registry) {

        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> updates = new ArrayList<>();

        names.put("#retryCount", NationalRegistriesRequest.COL_RETRY_COUNT);
        values.put(":retryCount", AttributeValue.builder().n(String.valueOf(retry)).build());
        updates.add("#retryCount = :retryCount");

        names.put("#attemptAfter", NationalRegistriesRequest.COL_ATTEMPTAFTER);
        values.put(":attemptAfter", AttributeValue.builder().s(formatInstant(attemptAfter)).build());
        updates.add("#attemptAfter = :attemptAfter");

        return updateStatus(pk, sk, NOT_WORKED, registry, names, values, updates);
    }

    @Override
    public Mono<NationalRegistriesRequest> incrementRetryAndAttemptAfter(String pk, String sk, Integer retry, Instant attemptAfter) {

        Map<String, String> names = new HashMap<>();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> updates = new ArrayList<>();

        names.put("#retryCount", NationalRegistriesRequest.COL_RETRY_COUNT);
        values.put(":retryCount", AttributeValue.builder().n(String.valueOf(retry)).build());
        updates.add("#retryCount = :retryCount");

        names.put("#attemptAfter", NationalRegistriesRequest.COL_ATTEMPTAFTER);
        values.put(":attemptAfter", AttributeValue.builder().s(formatInstant(attemptAfter)).build());
        updates.add("#attemptAfter = :attemptAfter");

        UpdateItemRequest request = UpdateItemRequest.builder().tableName(nationalRegistriesConfig.getDao().getRequestsTableName())
                .key(Map.of(NationalRegistriesRequest.COL_CORRELATION_ID, AttributeValue.builder().s(pk).build(),
                        NationalRegistriesRequest.COL_CREATED_AT, AttributeValue.builder().s(sk).build()))
                .updateExpression("SET " + String.join(", ", updates))
                .expressionAttributeNames(names)
                .expressionAttributeValues(values)
                .returnValues(ReturnValue.ALL_NEW)
                .build();

        return Mono.fromCallable(() -> dynamoDbClient.updateItem(request))
                .map(updateItemResponse -> NationalRegistriesRequest.attributeValueMapToNationalRegistriesRequest(updateItemResponse.attributes()));
    }

    /**
     * Esegue l'aggiornamento condizionale dello stato della richiesta.
     * Ogni modifica dello status aggiorna contestualmente anche registryStatus
     * secondo la forma:
     * registry#status
     * Esempio:
     * ANPR#NOT_WORKED
     * ANPR#WORKING
     * ANPR#WORKED
     * ANPR#ERROR
     * Se viene fornito un registry, viene aggiornato atomicamente insieme
     * allo status e al registryStatus.
     */
    public Mono<NationalRegistriesRequest> updateStatus(String pk, String sk, RequestStatusEnum newStatus, GatewayDownstreamService registry, Map<String, String> names, Map<String, AttributeValue> values, List<String> updates) {

        String conditionExpression = prepareStatusUpdate(newStatus, registry, names, values, updates);

        UpdateItemRequest request = UpdateItemRequest.builder().tableName(nationalRegistriesConfig.getDao().getRequestsTableName())
                .key(Map.of(NationalRegistriesRequest.COL_CORRELATION_ID, AttributeValue.builder().s(pk).build(),
                        NationalRegistriesRequest.COL_CREATED_AT, AttributeValue.builder().s(sk).build()))
                .updateExpression("SET " + String.join(", ", updates))
                .conditionExpression(conditionExpression)
                .expressionAttributeNames(names)
                .expressionAttributeValues(values)
                .returnValues(ReturnValue.ALL_NEW)
                .build();

        return Mono.fromCallable(() -> dynamoDbClient.updateItem(request))
                .onErrorMap(
                        ConditionalCheckFailedException.class,
                        e -> new PnInternalException(
                                String.format("Unable to transition to %s", newStatus),
                                400,
                                ERROR_CODE_NATIONAL_REGISTRIES_CONDITIONALCHECKFAILED
                        )
                )
                .map(updateItemResponse -> NationalRegistriesRequest.attributeValueMapToNationalRegistriesRequest(updateItemResponse.attributes()));
    }

    private String prepareStatusUpdate(RequestStatusEnum newStatus, GatewayDownstreamService registry, Map<String, String> names, Map<String, AttributeValue> values, List<String> updates) {

        String conditionExpression = retrieveConditionExpressionOnStatus(newStatus, values);
        Instant now = Instant.now();
        names.put("#status", NationalRegistriesRequest.COL_STATUS);
        values.put(":newStatus", AttributeValue.builder().s(newStatus.name()).build());
        updates.add("#status = :newStatus");

        if (Objects.nonNull(registry)) {
            names.put("#registry", NationalRegistriesRequest.COL_REGISTRY);
            values.put(":registry", AttributeValue.builder().s(registry.name()).build());
            updates.add("#registry = :registry");

            String registryStatus = String.join("#", registry.name(), newStatus.name());

            names.put("#registryStatus", NationalRegistriesRequest.COL_REGISTRY_STATUS);
            values.put(":registryStatus", AttributeValue.builder().s(registryStatus).build());
            updates.add("#registryStatus = :registryStatus");
        }

        names.put("#updatedAt", NationalRegistriesRequest.COL_UPDATED_AT);
        values.put(":updatedAt", AttributeValue.builder().s(now.toString()).build());
        updates.add("#updatedAt = :updatedAt");

        return conditionExpression;
    }

    /**
     * Determina lo stato atteso prima della transizione.
     * Transizioni consentite:
     * NOT_WORKED -> WORKING
     * WORKING    -> WORKED
     * WORKING    -> ERROR
     * WORKING    -> NOT_WORKED
     * NOT_WORKED -> ERROR
     */
    private String retrieveConditionExpressionOnStatus(RequestStatusEnum newStatus, Map<String, AttributeValue> values) {
        return switch (newStatus) {
            case WORKING -> {
                values.put(":expectedStatus", AttributeValue.builder().s(NOT_WORKED.name()).build());
                yield "#status = :expectedStatus";
            }
            case WORKED, NOT_WORKED -> {
                values.put(":expectedStatus", AttributeValue.builder().s(WORKING.name()).build());
                yield "#status = :expectedStatus";
            }
            case ERROR -> {
                values.put(":expectedStatus", AttributeValue.builder().s(WORKED.name()).build());
                yield "#status <> :expectedStatus";
            }
        };
    }

    private void addTtl(Map<String, String> names, Map<String, AttributeValue> values, List<String> updates) {
        Instant now = Instant.now();
        long ttl = now.plusSeconds(nationalRegistriesConfig.getBatchRequestTtl()).getEpochSecond();
        names.put("#ttl", NationalRegistriesRequest.COL_TTL);
        values.put(":ttl", AttributeValue.builder().n(Long.toString(ttl)).build());
        updates.add("#ttl = :ttl");
    }
}
