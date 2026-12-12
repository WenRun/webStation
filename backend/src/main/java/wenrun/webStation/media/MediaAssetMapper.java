package wenrun.webStation.media;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MediaAssetMapper {
    Usage measureWorkspace(@Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    Usage measureManagedStorage();
    int insertStage(@Param("asset") Asset asset);
    Asset lockStage(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    int bindStage(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    int retireAvatar(@Param("id") String id, @Param("workspaceId") String workspaceId);
    Asset readPrivate(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("userId") String userId);
    Asset readPublic(@Param("id") String id);
    List<String> garbageCandidates();
    int removeGarbage(@Param("id") String id);
    List<String> registeredInBucket(@Param("bucket") String bucket);

    record Asset(String id, String workspaceId, String purpose, int sizeBytes, int width, int height, Integer mobileSizeBytes) {
        boolean background() { return "background".equals(purpose); }
    }
    record Usage(long files, long bytes, long staged, long purposeFiles, long purposeBytes) {}
}
