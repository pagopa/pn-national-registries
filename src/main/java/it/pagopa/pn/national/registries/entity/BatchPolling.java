package it.pagopa.pn.national.registries.entity;

import lombok.Data;
import lombok.Getter;
import lombok.ToString;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

import java.time.Instant;
import java.time.LocalDateTime;

@Data
@ToString
@DynamoDbBean
public class BatchPolling {

    public static final String PK = "batchId";

    public static final String COL_POLLING_ID = "pollingId";
    public static final String COL_RETRY = "retry";

    public static final String COL_RETRY_IN_PROGRESS = "inProgressRetry";
    public static final String COL_TTL = "ttl";
    public static final String COL_STATUS = "status";
    public static final String COL_RESERVATION_ID = "reservationId";
    public static final String COL_LAST_RESERVED = "lastReserved";
    public static final String COL_TIMESTAMP = "timeStamp";
    public static final String COL_BATCH_SIZE = "batchSize";
    public static final String COL_FIRST_ATTEMPT_AFTER = "firstAttemptAfter";

    public static final String GSI_S = "status-index";

    @Getter(onMethod = @__({
            @DynamoDbPartitionKey,
            @DynamoDbAttribute(PK)
    }))
    private String batchId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_POLLING_ID)
    }))
    private String pollingId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RETRY)
    }))
    private Integer retry;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RETRY_IN_PROGRESS)
    }))
    private Integer inProgressRetry;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_TTL)
    }))
    private Long ttl;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_STATUS),
            @DynamoDbSecondaryPartitionKey(indexNames = GSI_S)
    }))
    private String status;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RESERVATION_ID)
    }))
    private String reservationId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_LAST_RESERVED)
    }))
    private LocalDateTime lastReserved;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_TIMESTAMP)
    }))
    private LocalDateTime createdAt;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_BATCH_SIZE)
    }))
    private Integer batchSize;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_FIRST_ATTEMPT_AFTER)
    }))
    private Instant firstAttemptAfter;
}
