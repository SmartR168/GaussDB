-- 01_schema.sql 已直接声明七个动作；此处仅清理可能存在的旧两值约束。
ALTER TABLE finance.command_request DROP CONSTRAINT IF EXISTS command_request_action_check;
ALTER TABLE finance.command_request DROP CONSTRAINT IF EXISTS command_request_action_check1;
CREATE TABLE finance.account_balance (
 b_number CHAR(30) PRIMARY KEY REFERENCES finance.bank_card(b_number),
 balance BIGINT NOT NULL CHECK (balance>=0),
 updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE finance.fund_flow (
 flow_id BIGSERIAL PRIMARY KEY,
 b_number CHAR(30) NOT NULL,
 direction VARCHAR(4) NOT NULL CHECK (direction IN ('IN','OUT')),
 amount BIGINT NOT NULL CHECK (amount>0),
 balance_after BIGINT NOT NULL CHECK (balance_after>=0),
 ref_action VARCHAR(16) NOT NULL CHECK (ref_action IN ('DEPOSIT','TRANSFER','BUY','REDEEM')),
 request_id VARCHAR(80) NOT NULL,
 counterparty CHAR(30),
 flow_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE finance.product_rate (
 p_id INTEGER PRIMARY KEY REFERENCES finance.financial_product(p_id),
 annual_rate_bp INTEGER NOT NULL CHECK (annual_rate_bp>=0 AND annual_rate_bp<=100000)
);
CREATE TABLE finance.product_quota (
 p_id INTEGER PRIMARY KEY REFERENCES finance.financial_product(p_id),
 total_quota BIGINT NOT NULL CHECK (total_quota>0),
 sold_quota BIGINT NOT NULL DEFAULT 0 CHECK (sold_quota>=0),
 CONSTRAINT product_quota_within_total CHECK (sold_quota<=total_quota)
);
CREATE TABLE finance.asset_income (
 a_id INTEGER PRIMARY KEY,
 a_client_id INTEGER NOT NULL,
 a_product_id INTEGER NOT NULL,
 settle_date DATE NOT NULL,
 held_days INTEGER NOT NULL CHECK (held_days>=0),
 annual_rate_bp INTEGER NOT NULL CHECK (annual_rate_bp>=0),
 computed_income BIGINT NOT NULL CHECK (computed_income>=0),
 settled_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE finance.audit_log (
 audit_id BIGSERIAL PRIMARY KEY,
 actor VARCHAR(64) NOT NULL,
 action VARCHAR(32) NOT NULL,
 target VARCHAR(80) NOT NULL,
 payload_hash CHAR(64) NOT NULL,
 result_code VARCHAR(16) NOT NULL CHECK (result_code IN ('SUCCESS','FAILED')),
 sql_state VARCHAR(8),
 logged_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_flow_card_time ON finance.fund_flow(b_number,flow_time);
CREATE INDEX idx_flow_request ON finance.fund_flow(request_id);
CREATE INDEX idx_income_client ON finance.asset_income(a_client_id);
CREATE INDEX idx_audit_actor_time ON finance.audit_log(actor,logged_at);
CREATE INDEX idx_audit_action ON finance.audit_log(action);
