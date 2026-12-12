package wenrun.webStation.appearance;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AppearanceMapper {
    Row defaults();
    Row personal(@Param("workspaceId") String workspaceId);
    List<String> gallery(@Param("scope") String scope);
    int saveDefaults(@Param("row") Row row, @Param("expected") long expected);
    int savePersonal(@Param("workspaceId") String workspaceId, @Param("row") Row row);
    int clearGallery(@Param("scope") String scope);
    int insertGallery(@Param("scope") String scope, @Param("images") List<GalleryEntry> images);

    record Row(String id, String name, String logoId, String options, long revision) {}
    record GalleryEntry(String id, String assetId, int ordinal) {}
}
