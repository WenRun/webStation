package wenrun.webStation.card;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface PluginCatalogMapper {
    String FIELDS = "type, listed, name_override, description_override, default_style, default_width, default_height, revision, "
            + "sort_order, recommended, default_config, default_appearance";

    @Select("SELECT " + FIELDS + " FROM plugin_catalog ORDER BY type")
    List<Row> list();

    @Select("SELECT " + FIELDS + " FROM plugin_catalog WHERE type = #{type} FOR SHARE")
    Row lockShared(@Param("type") String type);

    @Select("SELECT " + FIELDS + " FROM plugin_catalog WHERE type = #{type} FOR UPDATE")
    Row lockExclusive(@Param("type") String type);

    @Update("""
            UPDATE plugin_catalog SET name_override = #{row.nameOverride}, description_override = #{row.descriptionOverride},
              default_style = #{row.defaultStyle}, default_width = #{row.defaultWidth}, default_height = #{row.defaultHeight},
              sort_order = #{row.sortOrder}, recommended = #{row.recommended}, default_config = #{row.defaultConfig},
              default_appearance = #{row.defaultAppearance}, listed = #{row.listed}, revision = revision + 1
            WHERE type = #{row.type} AND revision = #{row.revision}
            """)
    int update(@Param("row") Row row);

    record Row(String type, boolean listed, String nameOverride, String descriptionOverride, String defaultStyle,
               Integer defaultWidth, Integer defaultHeight, long revision, int sortOrder, boolean recommended,
               String defaultConfig, String defaultAppearance) {}
}
