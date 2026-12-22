
package com.veridox.repository;

import com.veridox.model.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import java.util.Iterator;
import java.util.Optional;
import java.util.UUID;
import java.util.Locale;

@Repository
public class UserRepository {

    private final DynamoDbTable<User> table;

    public UserRepository(
            DynamoDbEnhancedClient enhancedClient,
            @Value("${app.dynamodb.users-table}") String tableName) {

        this.table = enhancedClient.table(
                tableName,
                TableSchema.fromBean(User.class)
        );
    }

    public User save(User user) {

        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }

        if (user.getId() == null || user.getId().isBlank()) {
            user.setId(UUID.randomUUID().toString());
        }

        // Store normalized values for case-insensitive lookups.
        user.setUsernameNormalized(normalize(user.getUsername()));
        user.setEmailNormalized(normalize(user.getEmail()));

        table.putItem(user);

        return user;
    }

    public Optional<User> findById(String id) {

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

    public Optional<User> findByUsername(String username) {
        return findByUsernameIgnoreCase(username);
    }

    public Optional<User> findByUsernameIgnoreCase(String username) {
        return findOneByIndex(
            "username-index",
            username.trim().toLowerCase(Locale.ROOT)
    );
    }

    public Optional<User> findByEmail(String email) {
        return findByEmailIgnoreCase(email);
    }

    public Optional<User> findByEmailIgnoreCase(String email) {
        return findOneByIndex(
            "email-index",
            email.trim().toLowerCase(Locale.ROOT)
        );
    }

    public boolean existsByEmail(String email) {
        return existsByEmailIgnoreCase(email);
    }

    public boolean existsByEmailIgnoreCase(String email) {
        return findByEmailIgnoreCase(email).isPresent();
    }

    public boolean existsByUsername(String username) {
        return existsByUsernameIgnoreCase(username);
    }

    public boolean existsByUsernameIgnoreCase(String username) {
        return findByUsernameIgnoreCase(username).isPresent();
    }

 private Optional<User> findOneByIndex(String indexName, String value) {

    DynamoDbIndex<User> index = table.index(indexName);

    QueryConditional condition = QueryConditional.keyEqualTo(
            Key.builder()
                    .partitionValue(value)
                    .build()
    );

    QueryEnhancedRequest request = QueryEnhancedRequest.builder()
            .queryConditional(condition)
            .build();

    for (Page<User> page : index.query(request)) {
        for (User user : page.items()) {
            return Optional.of(user);
        }
    }

    return Optional.empty();
}

    private String normalize(String value) {

        return value == null
                ? null
                : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    public void delete(User user) {

        if (user != null && user.getId() != null) {
            deleteById(user.getId());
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
