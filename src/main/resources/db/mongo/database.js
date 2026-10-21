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
 * tai khoan credit, subscription va Stripe duoc tao boi nghiep vu ung dung.
 *
 * Nguon: infrastructure/{credit,subscription,stripe}/persistence/*Document.java
 * Enum: domain/credit/{FeatureType,TransactionType}.java,
 *       domain/subscription/{PlanType,SubscriptionStatus}.java
 *
 * Quan he logic (MongoDB khong tao foreign key):
 *   user_id -> nguoi dung ben ngoai Payment
 *   tbl_credit_transactions.account_id -> tbl_credit_accounts._id
 *   stripe_customer_id -> Stripe customer (khong phai _id noi bo)
 *   stripe_subscription_id, stripe_payment_id, event_id -> Stripe IDs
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
        type: "String enum: PURCHASE | USAGE | REFUND | BONUS",
        amount: "Long",
        feature_type: "String enum: AI_GENERATION | STORAGE | QUIZ",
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
        stripe_customer_id: "String -- Stripe customer ID",
        stripe_subscription_id: "String -- Stripe subscription ID",
        plan_type: "String enum: FREE | PRO | ENTERPRISE",
        status: "String enum: ACTIVE | CANCELLED | PAST_DUE | INCOMPLETE",
        current_period_start: "Date",
        current_period_end: "Date",
        cancel_at_period_end: "Boolean -- mac dinh false",
        ...softDeleteFields,
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1 }, options: { name: "user_id_1" } }
      ]
    },
    {
      name: "tbl_stripe_customers",
      source: "StripeCustomerDocument",
      description: "Anh xa user_id sang Stripe customer ID.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String -- duy nhat tren toan collection, ke ca document inactive",
        stripe_customer_id: "String -- Stripe customer ID",
        ...softDeleteFields,
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1 }, options: { name: "user_id_1", unique: true } }
      ]
    },
    {
      name: "tbl_payment_history",
      source: "PaymentHistoryDocument",
      description: "Lich su thanh toan; status la String, khong phai SubscriptionStatus.",
      fields: {
        _id: "String trong Java -- @Id",
        user_id: "String -- ID nguoi dung",
        stripe_payment_id: "String -- Stripe payment ID",
        amount: "Long -- don vi theo logic thanh toan/currency, khong phai Decimal",
        currency: "String",
        status: "String",
        payment_method: "String",
        description: "String",
        ...auditFields
      },
      indexes: [
        { key: { user_id: 1 }, options: { name: "user_id_1" } }
      ]
    },
    {
      name: "tbl_processed_stripe_events",
      source: "ProcessedStripeEventDocument",
      description: "Danh dau Stripe event da xu ly de tranh lap; TTL 30 ngay.",
      fields: {
        _id: "String trong Java -- @Id",
        event_id: "String -- Stripe event ID, duy nhat",
        event_type: "String",
        processed_at: "Date -- moc tinh TTL; khong co @CreatedDate"
      },
      indexes: [
        { key: { event_id: 1 }, options: { name: "event_id_1", unique: true } },
        { key: { processed_at: 1 }, options: {
          name: "processed_at_1", expireAfterSeconds: 2592000
        } }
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
