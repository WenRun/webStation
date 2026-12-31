package wenrun.webStation.site;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SiteMapper {
    String selectPublicSiteName();
    Boolean selectRegistrationOpen();
    Boolean lockRegistrationOpen();
    String selectMediaStorage();
    @Select("SELECT qweather_settings FROM site_settings WHERE id = 1")
    String selectQWeatherSettings();
    Integer lockSettings();
    String selectSchemaVersion();
}
