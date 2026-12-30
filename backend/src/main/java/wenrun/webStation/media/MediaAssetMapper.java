package wenrun.webStation.media;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MediaAssetMapper {
    Usage measureWorkspace(@Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    Usage measureManagedStorage();
    int insertStage(@Param("asset") Asset asset);
    int insertRestoredIcon(@Param("asset") Asset asset);
    List<Asset> boundCardIcons(@Param("workspaceId") String workspaceId);
    Credit workspaceIconCredit(@Param("workspaceId") String workspaceId);
    int deleteUnreferencedCardIcon(@Param("id") String id, @Param("workspaceId") String workspaceId);
    Asset lockStage(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    int bindStage(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("purpose") String purpose);
    int retireAvatar(@Param("id") String id, @Param("workspaceId") String workspaceId);
    Asset readPrivate(@Param("id") String id, @Param("workspaceId") String workspaceId, @Param("userId") String userId);
    Asset readPublic(@Param("id") String id);
    List<String> garbageCandidates();
    Asset selectById(@Param("id") String id);
    int removeGarbage(@Param("id") String id);
    List<String> registeredInBucket(@Param("bucket") String bucket);

    // storageType 与 remoteUrl 标记资产的实际存储位置：local 走本地盘，远端类型按登记的定位符数组读取。
    record Asset(String id, String workspaceId, String purpose, int sizeBytes, int width, int height, Integer mobileSizeBytes,
                 String storageType, String remoteUrl) {
        boolean background() { return "background".equals(purpose); }
    }
    record Usage(long files, long bytes, long staged, long purposeFiles, long purposeBytes) {}
    record Credit(long files, long bytes) {}
}
