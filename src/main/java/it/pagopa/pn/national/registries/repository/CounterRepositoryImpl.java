package it.pagopa.pn.national.registries.repository;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.entity.CounterModel;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbAsyncTable;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedAsyncClient;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.UpdateItemEnhancedRequest;

@Component
@lombok.CustomLog
@RequiredArgsConstructor
public class CounterRepositoryImpl implements CounterRepository {

    private final DynamoDbEnhancedAsyncClient dynamoDbEnhancedAsyncClient;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private DynamoDbAsyncTable<CounterModel> table;

    @PostConstruct
    void initTable() {
        table = dynamoDbEnhancedAsyncClient.table(nationalRegistriesConfig.getDao().getCounterTableName(), TableSchema.fromClass(CounterModel.class));
    }

    @Override
    public Mono<CounterModel> getCounter(String eService) {
        log.logUpdateDynamoDBEntity(table.tableName(), eService);
        return Mono.fromFuture(table.updateItem(createUpdateItemEnhancedRequest(eService)))
                .map(counterModel -> counterModel);
    }

    protected UpdateItemEnhancedRequest<CounterModel> createUpdateItemEnhancedRequest(String eService) {
        CounterModel counterModel = new CounterModel();
        counterModel.setEservice(eService);
        return UpdateItemEnhancedRequest
                .builder(CounterModel.class)
                .item(counterModel)
                .build();
    }
}
