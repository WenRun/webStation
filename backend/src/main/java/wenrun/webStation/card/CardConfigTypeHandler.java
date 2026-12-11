package wenrun.webStation.card;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** JSON 列按文本绑定和读取，MySQL 保留原生 JSON 校验；只映射到树，不反序列化为任意类型。 */
public final class CardConfigTypeHandler extends BaseTypeHandler<JsonNode> {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public void setNonNullParameter(PreparedStatement statement, int index, JsonNode value, JdbcType type) throws SQLException {
        statement.setString(index, JSON.writeValueAsString(value));
    }

    @Override
    public JsonNode getNullableResult(ResultSet result, String column) throws SQLException {
        return read(result.getString(column));
    }

    @Override
    public JsonNode getNullableResult(ResultSet result, int index) throws SQLException {
        return read(result.getString(index));
    }

    @Override
    public JsonNode getNullableResult(CallableStatement statement, int index) throws SQLException {
        return read(statement.getString(index));
    }

    private static JsonNode read(String value) {
        return value == null ? null : JSON.readTree(value);
    }
}
