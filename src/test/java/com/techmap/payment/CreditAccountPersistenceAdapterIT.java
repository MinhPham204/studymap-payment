package com.techmap.payment;

import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class CreditAccountPersistenceAdapterIT {

    @Container
    static MongoDBContainer mongoDBContainer = new MongoDBContainer(
            DockerImageName.parse("mongo:7.0")).withCommand("--replSet", "rs0");

    @Autowired
    private CreditAccountPersistencePort creditAccountPersistencePort;

    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeEach
    void cleanUp() {
        mongoTemplate.dropCollection("tbl_credit_accounts");
    }

    @Test
    void findOrCreate_createsAccountOnFirstCall() {
        CreditAccount account = creditAccountPersistencePort.findOrCreateByUserId("user-it-1");
        assertThat(account).isNotNull();
        assertThat(account.getUserId()).isEqualTo("user-it-1");
        assertThat(account.getBalance()).isEqualTo(0L);
        assertThat(account.isActive()).isTrue();
    }

    @Test
    void findOrCreate_returnsSameAccountOnSecondCall() {
        CreditAccount first = creditAccountPersistencePort.findOrCreateByUserId("user-it-2");
        CreditAccount second = creditAccountPersistencePort.findOrCreateByUserId("user-it-2");
        assertThat(first.getId()).isEqualTo(second.getId());
        assertThat(mongoTemplate.findAll(
                com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument.class,
                "tbl_credit_accounts")).hasSize(1);
    }

    @Test
    void deductBalance_returnsUpdatedAccountWhenSufficient() {
        creditAccountPersistencePort.findOrCreateByUserId("user-it-3");
        creditAccountPersistencePort.addBalance("user-it-3", 100L, 100L);

        Optional<CreditAccount> result = creditAccountPersistencePort.deductBalance("user-it-3", 30L);

        assertThat(result).isPresent();
        assertThat(result.get().getBalance()).isEqualTo(70L);
    }

    @Test
    void deductBalance_returnsEmptyWhenInsufficientBalance() {
        creditAccountPersistencePort.findOrCreateByUserId("user-it-4");

        Optional<CreditAccount> result = creditAccountPersistencePort.deductBalance("user-it-4", 50L);

        assertThat(result).isEmpty();
    }

    @Test
    void softDelete_hidesAccountFromActiveQueries() {
        CreditAccount account = creditAccountPersistencePort.findOrCreateByUserId("user-it-5");
        creditAccountPersistencePort.softDelete(account.getId());

        Optional<CreditAccount> found = creditAccountPersistencePort.findByUserId("user-it-5");
        assertThat(found).isEmpty();
    }
}
