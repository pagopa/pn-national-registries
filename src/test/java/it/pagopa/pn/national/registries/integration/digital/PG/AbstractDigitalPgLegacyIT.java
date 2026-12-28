package it.pagopa.pn.national.registries.integration.digital.PG;

import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import org.junit.jupiter.api.BeforeEach;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Helper dei flussi digitali PG successivi a IPA (INIPEC, INAD, massivo), non ancora allineati ai nuovi flussi.
 * Le classi che la estendono hanno i test successivi a IPA disabilitati fino al refactor dei rispettivi registri.
 * I test sullo step IPA sono in {@link DigitalAddressPGTestIT}
 */
public abstract class AbstractDigitalPgLegacyIT extends AbstractNationalRegistriesComponentIT {

    protected static final String OUTPUT_QUEUE = "pn-national_registry_gateway_responses";
    protected static final String INPUT_DLQ_QUEUE = "pn-national_registry_gateway_inputs-DLQ";
    public static final String BATCH_REQUESTS_TABLE = "pn-batchRequests";
    public static final String BATCH_POLLING_TABLE = "pn-batchPolling";
    protected static final String NATIONAL_REGISTRIES_BATCHES_TABLE = "pn-NationalRegistriesBatches";
    protected static final String COUNTER_TABLE = "pn-counter";


    @BeforeEach
    void initLegacyDigitalBase() {
        drainQueue(INPUT_QUEUE);
        drainQueue(OUTPUT_QUEUE);
        drainQueue(INPUT_DLQ_QUEUE);
        clearTable(BATCH_REQUESTS_TABLE, "correlationId");
        clearTable(BATCH_POLLING_TABLE, "batchId");
        clearTable(NATIONAL_REGISTRIES_BATCHES_TABLE, "batchId", "sk");
        clearTable(NATIONAL_REGISTRIES_REQUESTS_TABLE, "correlationId", "createdAt");
        clearTable("pn-nationalRegistriesShedLock", "_id");
        clearTable(COUNTER_TABLE, "eservice");
    }

    protected void drainQueue(String queueName) {
        List<Message> messages;
        do {
            messages = receiveMessages(queueName, 10);
            messages.forEach(message -> deleteMessage(queueName, message));
        } while (!messages.isEmpty());
    }

    protected List<Message> receiveMessages(String queueName, int maxNumberOfMessages) {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(queueName)).join().queueUrl();
        return new ArrayList<>(sqsAsyncClient.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .maxNumberOfMessages(maxNumberOfMessages)
                        .waitTimeSeconds(1)
                        .messageAttributeNames("All")
                        .build())
                .join()
                .messages());
    }

    protected void deleteMessage(String queueName, Message message) {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(queueName)).join().queueUrl();
        sqsAsyncClient.deleteMessage(DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(message.receiptHandle())
                .build()).join();
    }

    protected void clearTable(String tableName, String partitionKey) {
        dynamoDbClient.scanPaginator(ScanRequest.builder().tableName(tableName).build())
                .items()
                .forEach(item -> dynamoDbClient.deleteItem(builder -> builder
                        .tableName(tableName)
                        .key(Map.of(partitionKey, item.get(partitionKey)))));
    }

    protected void clearTable(String tableName, String partitionKey, String sortKey) {
        dynamoDbClient.scanPaginator(ScanRequest.builder().tableName(tableName).build())
                .items()
                .forEach(item -> dynamoDbClient.deleteItem(builder -> builder
                        .tableName(tableName)
                        .key(Map.of(partitionKey, item.get(partitionKey), sortKey, item.get(sortKey)))));
    }
}
