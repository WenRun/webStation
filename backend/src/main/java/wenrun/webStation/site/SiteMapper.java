package wenrun.webStation.site;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SiteMapper {
    String selectPublicSiteName();
    Boolean selectRegistrationOpen();
    Boolean lockRegistrationOpen();
    String selectMediaStorage();
    Integer lockSettings();
    String selectSchemaVersion();
}
