/**
 * PAYMENT-DB -- ban mo ta database theo code Payment Service hien tai.
 * MongoDB khong dung SQL; file nay chay bang mongosh.
 *
 * Xem cau truc (chi doc, khong sua database), tu thu muc goc StudyMap:
 * mongosh "mongodb://localhost:27017/payment-db?replicaSet=rs0&directConnection=true" --file payment-service/src/main/resources/db/mongo/database.js
 *
 * De tao collections va indexes: doi INITIALIZE_DATABASE thanh true.
 * Khong tu dong chay khi Spring Boot khoi dong. Khong chen giao dich gia.
 * Khong phai backup/export du lieu dang chay. Khong chua du lieu seed:
 * tai khoan credit, subscription va payment duoc tao boi nghiep vu ung dung.
 *
 * Nguon: infrastructure/{credit,payment,subscription}/persistence/*Document.java
 * Enum: domain/credit/{FeatureType,TransactionType}.java,
 *       domain/subscription/{PlanType,SubscriptionStatus}.java
 *
 * Quan he logic (MongoDB khong tao foreign key):
 *   user_id -> nguoi dung ben ngoai Payment
 *   tbl_credit_transactions.account_id -> tbl_credit_accounts._id
 *   order_id, grant_id, transaction_id -> cac document Payment lien quan
 *
 * Cac fields ben duoi la tai lieu, KHONG phai JSON Schema validator.
 * String @Id co the duoc Spring Data chuyen thanh ObjectId neu hop le;
 * khong ep buoc _id phai la UUID. Spring Data co the them truong _class.
 * Java Instant -> BSON Date; Java long -> BSON Long; enum -> String.
 * Truong tham chieu co the thieu/null; MongoDB khong enforce required.
 */

(() => {
  const INITIALIZE_DATABASE = false;
  const paymentDb = db.getSiblingDB("payment-db");
  const auditFields = {
    created_at: "Date -- @CreatedDate",
    updated_at: "Date -- @LastModifiedDate"
  };
  const softDeleteFields = {
    is_active: "Boolean -- mac dinh true",
    deleted_at: "Date | null -- xoa mem"
  };

  const collections = [
    {
      name: "tbl_credit_accounts",
      source: "CreditAccountDocument",
      description: "So du credit cua nguoi dung; moi user chi co mot account active.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String -- ID nguoi dung",
        balance: "Long -- mac dinh 0",
        lifetime_earned: "Long -- mac dinh 0",
        lifetime_spent: "Long -- mac dinh 0",
        ...softDeleteFields,
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1 }, options: {
          name: "user_id_1", unique: true, partialFilterExpression: { is_active: true }
        } }
      ]
    },
    {
      name: "tbl_credit_transactions",
      source: "CreditTransactionDocument",
      description: "Lich su cong/tru credit, lien ket account_id voi credit account.",
      fields: {
        _id: "String trong Java -- @Id",
        account_id: "String -- tham chieu tbl_credit_accounts._id",
        type: "String enum: PURCHASE | USAGE | REFUND | BONUS | EXPIRATION",
        amount: "Long",
        feature_type: "String enum: AI_GENERATION | STORAGE | QUIZ",
        source: "String enum: FREE | PRO | PURCHASE; null for legacy rows",
        expires_at: "Date | null; grant expiry for earned ledger entries",
        request_fingerprint: "SHA-256 cua userId/feature/amount/description cho consume idempotency",
        description: "String",
        reference_id: "String -- tham chieu nghiep vu/chong xu ly trung",
        ...softDeleteFields,
        ...auditFields
      },
      indexes: [
        { key: { account_id: 1, created_at: -1 }, options: { name: "account_created_idx" } },
        // Java dang khai bao unique=true, sparse=true, partialFilter={is_active:true}.
        // MongoDB 7 khong cho ket hop sparse voi partialFilterExpression:
        // https://www.mongodb.com/docs/v7.0/core/index-partial/#restrictions
        // Ban chay duoc duoi day dung partial filter de chi index reference_id
        // ton tai tren document active (gan voi y nghia sparse + partial).
        // Khac biet nay duoc ghi ro; file KHONG sua annotation Java.
        // $exists:true van bao gom null explicit, giong sparse index.
        { key: { reference_id: 1 }, options: {
          name: "reference_id_1", unique: true,
          partialFilterExpression: { is_active: true, reference_id: { $exists: true } }
        } }
      ]
    },
    {
      name: "tbl_subscriptions",
      source: "SubscriptionDocument",
      description: "Goi dang ky va chu ky thanh toan cua nguoi dung.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String -- ID nguoi dung",
        provider_customer_id: "String -- customer ID cua payment provider neu co",
        provider_subscription_id: "String -- subscription ID cua provider neu co",
        billing_channel: "String enum: PAYOS | STRIPE | null (du lieu cu co ky tra phi duoc hieu la PAYOS)",
        plan_type: "String enum: FREE | PRO | PREMIUM | ENTERPRISE",
        status: "String enum: ACTIVE | CANCELLED | PAST_DUE | INCOMPLETE",
        current_period_start: "Date",
        current_period_end: "Date",
        cancel_at_period_end: "Boolean -- mac dinh false",
        ...softDeleteFields,
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1 }, options: { name: "user_id_1" } },
        { key: { user_id: 1, status: 1, updated_at: -1 }, options: { name: "admin_subscription_user_status_updated_idx" } },
        { key: { provider_subscription_id: 1 }, options: { name: "provider_subscription_id_1", sparse: true } }
      ]
    },
    {
      name: "tbl_payment_orders",
      source: "PaymentOrderDocument",
      description: "Order VND noi bo va snapshot catalog bat bien; order_code sinh tu counter MongoDB.",
      fields: {
        _id: "String trong Java -- @Id",
        order_code: "Long -- duy nhat, PayOS orderCode",
        user_id: "String -- chu order",
        order_type: "String enum: PRO_PERIOD | CREDIT_TOP_UP",
        product_snapshot: "Object -- productCode, amountVnd, currency, credits, period va resource limits",
        status: "String enum: PENDING | PAID | FULFILLED | CANCELLED | EXPIRED | REVIEW_REQUIRED",
        provider: "String -- PAYOS",
        payment_link_id: "String",
        checkout_url: "String",
        link_expires_at: "Date",
        paid_at: "Date",
        fulfilled_at: "Date",
        request_key: "String -- idempotency key theo user",
        request_fingerprint: "String -- orderType va productCode",
        version: "Long -- optimistic locking",
        ...auditFields
      },
      indexes: [
        { key: { order_code: 1 }, options: { name: "order_code_1", unique: true } },
        { key: { user_id: 1 }, options: { name: "user_id_1" } },
        { key: { user_id: 1, request_key: 1 }, options: { name: "user_request_key_unique_idx", unique: true } },
        { key: { status: 1, created_at: 1 }, options: { name: "order_status_created_idx" } },
        { key: { user_id: 1, status: 1, created_at: -1 }, options: { name: "admin_user_status_created_idx" } }
      ]
    },
    {
      name: "tbl_payment_support_cases",
      source: "PaymentSupportCaseDocument",
      description: "Admin support ownership and append-only case activity; no payment or credit mutation.",
      fields: {
        _id: "String -- orderCode",
        order_code: "Long -- unique support case key",
        assigned_to: "String -- authenticated admin subject",
        outcome: "String enum SupportCaseOutcome -- support workflow only",
        events: "Array -- request_id, action, actor, note, outcome, occurred_at",
        created_at: "Date",
        updated_at: "Date",
        version: "Long -- optimistic version"
      },
      indexes: [
        { key: { order_code: 1 }, options: { name: "order_code_1", unique: true } }
      ]
    },
    {
      name: "payment_catalog_versions",
      source: "PlanCatalogVersionDocument",
      description: "Immutable admin-published catalog snapshots; existing orders keep their own product_snapshot.",
      fields: {
        _id: "String UUID",
        sequence: "Long -- monotonically increasing, unique",
        published_at: "Date",
        published_by: "String -- admin subject",
        before_snapshot: "Object -- immutable catalog snapshot immediately before publication",
        plans: "Array<Plan> -- includes active/visible metadata",
        credit_packages: "Array<CreditPackage> -- includes active/visible metadata"
      },
      indexes: [
        { key: { sequence: 1 }, options: { name: "catalog_sequence_unique_idx", unique: true } }
      ]
    },
    {
      name: "payment_catalog_state",
      source: "PlanCatalogStateDocument",
      description: "Singleton pointer to the active immutable catalog version; optimistic version protects concurrent publish.",
      fields: {
        _id: "String fixed value active",
        version_id: "String -- active PlanCatalogVersionDocument id",
        sequence: "Long",
        version: "Long -- Spring Data @Version"
      },
      indexes: []
    },
    {
      name: "tbl_payments",
      source: "PaymentRecordDocument",
      description: "Giao dich da duoc payment provider xac nhan, toi da mot payment/order.",
      fields: {
        _id: "String trong Java -- @Id",
        order_id: "String -- tham chieu tbl_payment_orders._id, duy nhat",
        order_code: "Long -- PayOS orderCode",
        provider_transaction_id: "String -- duy nhat",
        user_id: "String -- chu payment",
        provider: "String -- PAYOS",
        amount_vnd: "Long",
        currency: "String -- VND",
        status: "String",
        payment_link_id: "String",
        paid_at: "Date",
        ...auditFields
      },
      indexes: [
        { key: { order_id: 1 }, options: { name: "order_id_1", unique: true } },
        { key: { provider_transaction_id: 1 }, options: { name: "provider_transaction_id_1", unique: true } },
        { key: { user_id: 1, status: 1, created_at: -1 }, options: { name: "admin_payment_user_status_created_idx" } },
        { key: { order_code: 1, created_at: -1 }, options: { name: "admin_payment_order_code_idx" } }
      ]
    },
    {
      name: "tbl_processed_payment_callbacks",
      source: "ProcessedPaymentCallbackDocument",
      description: "Audit/deduplicate callback; chi luu payload hash, khong luu signature hoac raw secret.",
      fields: {
        _id: "String trong Java -- @Id",
        callback_identity: "String -- duy nhat",
        payload_hash: "String -- SHA-256",
        order_code: "Long",
        provider: "String -- PAYOS",
        outcome: "String",
        received_at: "Date"
      },
      indexes: [
        { key: { callback_identity: 1 }, options: { name: "callback_identity_1", unique: true } }
      ]
    },
    {
      name: "tbl_payment_order_counters",
      source: "OrderCodeCounterDocument",
      description: "Counter sequence atomically cap orderCode tu findAndModify.",
      fields: {
        _id: "String -- counter key co dinh payment_order_code",
        sequence_value: "Long"
      },
      indexes: []
    },
    {
      name: "tbl_credit_grants",
      source: "CreditGrantDocument",
      description: "Ba nguon credit FREE/PRO/PURCHASE co so du va thoi han doc lap.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String",
        source: "String enum: FREE | PRO | PURCHASE",
        original_amount: "Long",
        remaining_amount: "Long",
        starts_at: "Date",
        expires_at: "Date | null -- PURCHASE khong het han",
        period_key: "String | null -- FREE YYYY-MM theo Asia/Ho_Chi_Minh",
        order_id: "String | null -- PRO/PURCHASE order",
        grant_key: "String -- idempotency key, duy nhat",
        status: "String enum: ACTIVE | EXPIRED | DEPLETED | REVOKED",
        version: "Long -- optimistic locking",
        ...auditFields
      },
      indexes: [
        { key: { grant_key: 1 }, options: { name: "grant_key_1", unique: true } },
        { key: { user_id: 1 }, options: { name: "user_id_1" } },
        { key: { user_id: 1, source: 1, expires_at: 1 }, options: { name: "user_source_expiry_idx" } }
      ]
    },
    {
      name: "tbl_credit_transaction_allocations",
      source: "CreditTransactionAllocationDocument",
      description: "Phan bo mot ledger transaction qua grant credit; expiration duoc tra tu grant goc.",
      fields: {
        _id: "String trong Java -- @Id",
        transaction_id: "String -- tham chieu tbl_credit_transactions._id",
        grant_id: "String -- tham chieu tbl_credit_grants._id",
        source: "String enum: FREE | PRO | PURCHASE",
        amount: "Long",
        ...auditFields
      },
      indexes: [
        { key: { transaction_id: 1, grant_id: 1 }, options: { name: "transaction_grant_unique_idx", unique: true } },
        { key: { grant_id: 1, created_at: -1 }, options: { name: "grant_created_idx" } }
      ]
    },
    {
      name: "tbl_payment_outbox",
      source: "PaymentOutboxDocument",
      description: "Transactional outbox gui RabbitMQ voi eventId on dinh va retry duoc.",
      fields: {
        _id: "String trong Java -- @Id",
        event_id: "String -- duy nhat",
        event_type: "String",
        routing_key: "String",
        aggregate_id: "String",
        payload: "Object -- event payload, khong chua credential/payment secret",
        status: "String enum: PENDING | SENT",
        attempt_count: "Integer",
        next_attempt_at: "Date",
        sent_at: "Date | null",
        version: "Long -- optimistic locking",
        ...auditFields
      },
      indexes: [
        { key: { event_id: 1 }, options: { name: "event_id_1", unique: true } },
        { key: { status: 1, next_attempt_at: 1 }, options: { name: "outbox_status_retry_idx" } }
      ]
    },
    {
      name: "tbl_renewal_reminders",
      source: "RenewalReminderDocument",
      description: "Trang thai nhac gia han theo user va ky PRO da het han.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String",
        expired_period_end: "Date",
        event_id: "String -- eventId subscription.expired",
        status: "String enum: ACTIVE | SNOOZED | DECLINED | PAID",
        snoozed_until: "Date | null",
        email_status: "String -- PENDING | SENT | FAILED",
        notification_status: "String -- PENDING | SENT | FAILED",
        version: "Long -- optimistic locking",
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1, expired_period_end: 1 }, options: { name: "user_expired_period_unique_idx", unique: true } },
        { key: { event_id: 1 }, options: { name: "event_id_1" } }
      ]
    },
    {
      name: "tbl_stripe_webhook_events",
      source: "StripeWebhookEventDocument",
      description: "Nhat ky event webhook Stripe da nhan, dung de xu ly idempotent.",
      fields: {
        _id: "String trong Java -- @Id",
        event_id: "String -- Stripe event id, unique",
        event_type: "String",
        object_id: "String | null -- invoice/subscription/session id",
        status: "String enum: PROCESSING | PROCESSED | FAILED | UNMATCHED",
        failure_reason: "String | null",
        processed_at: "Date | null",
        ...auditFields
      },
      indexes: [
        { key: { event_id: 1 }, options: { name: "uq_stripe_webhook_event_id", unique: true } }
      ]
    },
    {
      name: "tbl_stripe_catalog_refs",
      source: "StripeCatalogRefDocument",
      description: "Anh xa khoa catalog -> Stripe Product/Price id (tao idempotent, cache).",
      fields: {
        _id: "String trong Java -- @Id",
        ref_key: "String, unique -- PRODUCT:<planCode> hoac PRICE:<planCode>:<amountVnd>:<interval>:<count>",
        provider_id: "String -- Stripe Product/Price id",
        created_at: "Date"
      },
      indexes: [
        { key: { ref_key: 1 }, options: { name: "uq_stripe_catalog_ref_key", unique: true } }
      ]
    },
    {
      name: "tbl_stripe_customer_refs",
      source: "StripeCustomerRefDocument",
      description: "Anh xa userId -> Stripe customer (mot customer cho moi user).",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String, unique",
        customer_id: "String -- Stripe customer id",
        test_clock_id: "String | null -- chi dung demo voi Test Clock",
        created_at: "Date"
      },
      indexes: [
        { key: { user_id: 1 }, options: { name: "uq_stripe_customer_user_id", unique: true } }
      ]
    }
  ];

  // Moi collection tu co unique index _id_ do MongoDB tao.
  // Danh sach tren mo ta index trong annotations, khong khang dinh chung
  // da ton tai tren DB dang chay. Cau hinh hien tai khong bat auto-index-creation.
  print("Database: " + paymentDb.getName());
  print("Mode: " + (INITIALIZE_DATABASE ? "initialize collections/indexes" : "read-only documentation"));
  for (const definition of collections) {
    print("\n=== " + definition.name + " (" + definition.source + ") ===");
    print(definition.description);
    printjson({ fields: definition.fields, indexes: definition.indexes });

    if (INITIALIZE_DATABASE) {
      if (!paymentDb.getCollectionNames().includes(definition.name)) {
        paymentDb.createCollection(definition.name);
      }
      for (const index of definition.indexes) {
        // Khong drop index/collection, khong xoa du lieu. Neu DB hien tai co
        // index xung dot hoac du lieu trung unique key, MongoDB se bao loi.
        // TTL index co the tu xoa event cu hon 30 ngay sau khi duoc tao.
        paymentDb.getCollection(definition.name).createIndex(index.key, index.options);
      }
    }
  }
})();
