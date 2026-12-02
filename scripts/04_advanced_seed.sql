INSERT INTO finance.product_rate(p_id,annual_rate_bp) VALUES (1,350);
INSERT INTO finance.product_rate(p_id,annual_rate_bp) VALUES (2,420);
INSERT INTO finance.product_rate(p_id,annual_rate_bp) VALUES (3,560);
INSERT INTO finance.product_rate(p_id,annual_rate_bp) VALUES (4,480);
INSERT INTO finance.product_quota(p_id,total_quota,sold_quota)
 SELECT p.p_id,100000,COALESCE(SUM(a.a_quantity),0)
 FROM finance.financial_product p
 LEFT JOIN finance.financial_asset a ON a.a_product_id=p.p_id
 GROUP BY p.p_id;
INSERT INTO finance.account_balance(b_number,balance) SELECT b_number,0 FROM finance.bank_card;
