package it.pagopa.pn.national.registries.entity;

import lombok.Data;
import lombok.Getter;
import lombok.ToString;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

import java.time.LocalDateTime;


@Data
@ToString
@DynamoDbBean
public class BatchRequest {

    public static final String PK = "correlationId";

    public static final String COL_CF = "cf";
    public static final String COL_BATCH_ID = "batchId";
    public static final String COL_RETRY = "retry";
    public static final String COL_TTL = "ttl";
    public static final String COL_CLIENT_ID = "clientId";
    public static final String COL_STATUS = "status";
    public static final String COL_LAST_RESERVED = "lastReserved";
    public static final String COL_RESERVATION_ID = "reservationId";
    public static final String COL_TIMESTAMP = "timeStamp";
    public static final String COL_SEND_STATUS = "sendStatus";
    public static final String COL_MESSAGE = "message";
    public static final String COL_ESERVICE = "eservice";
    public static final String COL_REQUEST_DATE = "referenceRequestDate";
    public static final String COL_RECIPIENT_TYPE = "recipientType";
    public static final String COL_AWS_MESSAGE_ID = "aws-messageId";
    public static final String GSI_BL = "batchId-lastReserved-index";
    public static final String GSI_S = "status-index";
    public static final String GSI_SSL = "sendStatus-lastReserved-index";

    @Getter(onMethod = @__({
            @DynamoDbPartitionKey,
            @DynamoDbAttribute(PK)
    }))
    private String correlationId;

    @ToString.Exclude
    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_CF)
    }))
    private String cf;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_BATCH_ID),
            @DynamoDbSecondaryPartitionKey(indexNames = GSI_BL)
    }))
    private String batchId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RETRY)
    }))
    private Integer retry;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_TTL)
    }))
    private Long ttl;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_CLIENT_ID)
    }))
    private String clientId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_STATUS),
            @DynamoDbSecondaryPartitionKey(indexNames = GSI_S)
    }))
    private String status;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_LAST_RESERVED),
            @DynamoDbSecondarySortKey(indexNames = {GSI_BL, GSI_SSL})
    }))
    private LocalDateTime lastReserved;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RESERVATION_ID)
    }))
    private String reservationId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_TIMESTAMP)
    }))
    private LocalDateTime createdAt;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_SEND_STATUS),
            @DynamoDbSecondaryPartitionKey(indexNames = GSI_SSL)
    }))
    private String sendStatus;

    @ToString.Exclude
    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_MESSAGE)
    }))
    private String message;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_ESERVICE)
    }))
    private String eservice;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_REQUEST_DATE)
    }))
    private LocalDateTime referenceRequestDate;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_AWS_MESSAGE_ID)
    }))
    private String awsMessageId;

    @Getter(onMethod = @__({
            @DynamoDbAttribute(COL_RECIPIENT_TYPE)
    }))
    private String recipientType;
}
