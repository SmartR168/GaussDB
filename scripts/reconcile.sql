\set ON_ERROR_STOP on
\pset pager off
SELECT 'card balance equals net fund flow' AS invariant,count(*) AS violations
 FROM finance.account_balance b
 WHERE b.balance<>(SELECT COALESCE(SUM(CASE WHEN f.direction='IN' THEN f.amount ELSE -f.amount END),0)
                   FROM finance.fund_flow f WHERE f.b_number=b.b_number);
SELECT 'sold quota equals current holdings' AS invariant,count(*) AS violations
 FROM finance.product_quota q
 WHERE q.sold_quota<>(SELECT COALESCE(SUM(a.a_quantity),0) FROM finance.financial_asset a WHERE a.a_product_id=q.p_id);
SELECT 'every card has exactly one balance row' AS invariant,count(*) AS violations
 FROM finance.bank_card b WHERE NOT EXISTS (SELECT 1 FROM finance.account_balance a WHERE a.b_number=b.b_number);
SELECT 'every committed investment request has one event' AS invariant,count(*) AS violations
 FROM finance.command_request r WHERE r.result_code='SUCCESS' AND r.action IN ('BUY','REDEEM')
 AND NOT EXISTS (SELECT 1 FROM finance.transaction_event e WHERE e.request_id=r.request_id);
SELECT 'settled income references an existing holding' AS invariant,count(*) AS violations
 FROM finance.asset_income i WHERE NOT EXISTS (SELECT 1 FROM finance.financial_asset a WHERE a.a_id=i.a_id);
SELECT 'no flow row records a negative balance' AS invariant,count(*) AS violations
 FROM finance.fund_flow WHERE balance_after<0;
SELECT b_number,balance,updated_at FROM finance.account_balance ORDER BY b_number;
SELECT q.p_id,p.p_name,q.total_quota,q.sold_quota,r.annual_rate_bp
 FROM finance.product_quota q JOIN finance.financial_product p ON p.p_id=q.p_id
 LEFT JOIN finance.product_rate r ON r.p_id=q.p_id ORDER BY q.p_id;
SELECT action,result_code,count(*) AS entries FROM finance.audit_log GROUP BY action,result_code ORDER BY action,result_code;
