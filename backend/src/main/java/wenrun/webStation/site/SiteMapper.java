package wenrun.webStation.site;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SiteMapper {
    String selectPublicSiteName();
    String selectPublishingWorkspace();
    String readPublishingWorkspaceForShare();
    Boolean selectRegistrationOpen();
    Boolean lockRegistrationOpen();
    String selectMediaStorage();
    Integer lockSettings();
    int assignPublishingWorkspace(@Param("workspaceId") String workspaceId);
    String selectSchemaVersion();
}
