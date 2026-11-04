package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.infrastructure.credit.mapper.CreditAccountMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class CreditAccountPersistenceAdapter implements CreditAccountPersistencePort {

    private final CreditAccountRepository repository;
    private final MongoTemplate mongoTemplate;

    @Override
    public CreditAccount findOrCreateByUserId(String userId) {
        return repository.findByUserIdAndActiveTrue(userId)
                .map(CreditAccountMapper::toDomain)
                .orElseGet(() -> {
                    CreditAccountDocument doc = CreditAccountDocument.builder()
                            .userId(userId)
                            .balance(0L)
                            .lifetimeEarned(0L)
                            .lifetimeSpent(0L)
                            .active(true)
                            .build();
                    try {
                        return CreditAccountMapper.toDomain(repository.save(doc));
                    } catch (Exception e) {
                        // Race condition: another thread inserted first; fetch the existing one
                        return repository.findByUserIdAndActiveTrue(userId)
                                .map(CreditAccountMapper::toDomain)
                                .orElseThrow();
                    }
                });
    }

    @Override
    public Optional<CreditAccount> findByUserId(String userId) {
        return repository.findByUserIdAndActiveTrue(userId).map(CreditAccountMapper::toDomain);
    }

    @Override
    public CreditAccount save(CreditAccount account) {
        return CreditAccountMapper.toDomain(repository.save(CreditAccountMapper.toDocument(account)));
    }

    @Override
    public Optional<CreditAccount> deductBalance(String userId, long amount) {
        Query query = Query.query(
                Criteria.where("user_id").is(userId)
                        .and("is_active").is(true)
                        .and("balance").gte(amount));
        Update update = new Update()
                .inc("balance", -amount)
                .inc("lifetime_spent", amount)
                .set("updated_at", Instant.now());
        CreditAccountDocument updated = mongoTemplate.findAndModify(
                query, update, FindAndModifyOptions.options().returnNew(true),
                CreditAccountDocument.class);
        return Optional.ofNullable(updated).map(CreditAccountMapper::toDomain);
    }

    @Override
    public void addBalance(String userId, long amount, long lifetimeEarned) {
        Query query = Query.query(Criteria.where("user_id").is(userId).and("is_active").is(true));
        Update update = new Update()
                .inc("balance", amount)
                .inc("lifetime_earned", lifetimeEarned)
                .set("updated_at", Instant.now());
        // Upsert: if account doesn't exist yet, create it
        mongoTemplate.upsert(query, update, CreditAccountDocument.class);
    }

    @Override
    public CreditAccount updateBalanceProjection(String userId, long availableBalance, long spentAmount) {
        Query query = Query.query(Criteria.where("user_id").is(userId).and("is_active").is(true));
        Update update = new Update().set("balance", availableBalance)
                .inc("lifetime_spent", spentAmount).set("updated_at", Instant.now());
        CreditAccountDocument updated = mongoTemplate.findAndModify(query, update,
                FindAndModifyOptions.options().returnNew(true), CreditAccountDocument.class);
        if (updated == null) throw new IllegalStateException("Credit account disappeared during debit");
        return CreditAccountMapper.toDomain(updated);
    }

    @Override
    public void softDelete(String id) {
        Query query = Query.query(Criteria.where("_id").is(id));
        Update update = new Update()
                .set("is_active", false)
                .set("deleted_at", Instant.now());
        mongoTemplate.updateFirst(query, update, CreditAccountDocument.class);
    }
}
