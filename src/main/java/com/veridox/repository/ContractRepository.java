
package com.veridox.repository;
import java.util.Collection;
import com.veridox.model.Contract;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import java.util.ArrayList;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ContractRepository {

    private final DynamoDbTable<Contract> table;

    public ContractRepository(
            DynamoDbEnhancedClient enhancedClient,
            @Value("${app.dynamodb.contracts-table}") String tableName) {

        this.table = enhancedClient.table(
                tableName,
                TableSchema.fromBean(Contract.class)
        );
    }

    public Contract save(Contract contract) {

        if (contract == null) {
            throw new IllegalArgumentException(
                    "Contract cannot be null"
            );
        }

        if (contract.getId() == null || contract.getId().isBlank()) {
            contract.setId(UUID.randomUUID().toString());
        }

        table.putItem(contract);

        return contract;
    }

    public Optional<Contract> findById(String id) {

        if (id == null || id.isBlank()) {
            return Optional.empty();
        }

        return Optional.ofNullable(
                table.getItem(
                        Key.builder()
                                .partitionValue(id)
                                .build()
                )
        );
    }

    public List<Contract> findByOwnerUsername(String username) {

        return queryByOwner(username);
    }

    public List<Contract> findByOwnerUsernameAndStatusIn(
            String username,
            List<String> statuses) {

        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }

        return queryByOwner(username)
                .stream()
                .filter(contract ->
                        contract.getStatus() != null
                                && statuses.contains(contract.getStatus())
                )
                .toList();
    }

public List<Contract> findByStatusIn(Collection<String> statuses) {

    List<Contract> contracts = new ArrayList<>();

    if (statuses == null || statuses.isEmpty()) {
        return contracts;
    }

    for (Page<Contract> page : table.scan()) {

        List<Contract> pageContracts = page.items();

        for (Contract contract : pageContracts) {

            if (statuses.contains(contract.getStatus())) {
                contracts.add(contract);
            }
        }
    }

    return contracts;
}

private List<Contract> queryByOwner(String username) {

    if (username == null || username.isBlank()) {
        return List.of();
    }

    QueryConditional condition = QueryConditional.keyEqualTo(
            Key.builder()
                    .partitionValue(username)
                    .build()
    );

    List<Contract> contracts = new ArrayList<>();

    for (Page<Contract> page : table.index("owner-upload-date-index")
            .query(request ->
                    request.queryConditional(condition))) {

        contracts.addAll(page.items());
    }

    return contracts;
}
    public long deleteByOwnerUsername(String username) {

        List<Contract> contracts = queryByOwner(username);

        contracts.forEach(this::delete);

        return contracts.size();
    }

    public void delete(Contract contract) {

        if (contract != null && contract.getId() != null) {
            deleteById(contract.getId());
        }
    }

    public void deleteById(String id) {

        if (id == null || id.isBlank()) {
            return;
        }

        table.deleteItem(
                Key.builder()
                        .partitionValue(id)
                        .build()
        );
    }
}
