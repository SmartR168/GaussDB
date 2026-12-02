package expt.db.finance.dao;
import expt.db.finance.DBUtils;
import java.sql.*;
import java.util.*;

public final class ProductQuota {
    private final Connection c;
    public ProductQuota(Connection c) { this.c=c; }
    public List<Map<String,Object>> list() throws SQLException {
        return DBUtils.query(c,"SELECT q.p_id,p.p_name,q.total_quota,q.sold_quota,q.total_quota-q.sold_quota AS remaining_quota,r.annual_rate_bp"
            +" FROM finance.product_quota q JOIN finance.financial_product p ON p.p_id=q.p_id"
            +" LEFT JOIN finance.product_rate r ON r.p_id=q.p_id ORDER BY q.p_id");
    }
    public List<Map<String,Object>> lock(int product) throws SQLException {
        return DBUtils.query(c,"SELECT p_id,total_quota,sold_quota FROM finance.product_quota WHERE p_id=? FOR UPDATE",product);
    }
    public int addSold(int product,long delta) throws SQLException {
        return DBUtils.update(c,"UPDATE finance.product_quota SET sold_quota=sold_quota+? WHERE p_id=?",delta,product);
    }
}
