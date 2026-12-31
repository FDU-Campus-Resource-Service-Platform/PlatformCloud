package com.oriole.platform.resource.api;

import com.oriole.platform.resource.api.ResourceModels.BuildingView;
import com.oriole.platform.resource.api.ResourceModels.CampusView;
import com.oriole.platform.resource.api.ResourceModels.FloorView;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatLocation;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import java.util.List;
import java.util.Optional;

public interface ResourceCatalog {

    /** 为已授权的预约或候选批量补全位置，包含历史停用座位。 */
    List<SeatLocation> locations(List<Long> ids);

    List<CampusView> listCampuses();

    List<BuildingView> listBuildings(long campusId);

    List<FloorView> listFloors(long buildingId);

    List<RoomView> listRooms(long floorId);

    RoomView getRoom(long roomId);

    /**
     * 整室写入前锁定房间并核对启停和直接归属。提交申请时传所选楼层，按已存房间占用时楼层传 null。
     * 申请人须来自已认证身份或已保存的申请。无身份的兼容入口仅可使用全校开放房间。
     */
    boolean lockBookableRoom(long roomId, Long floorId, Long applicantId);

    /** 仅用于确定房间锁的对象。取得锁后仍需通过 activeSeats 核对可用性和访问范围。 */
    Optional<Long> roomIdOfSeat(long seatId);

    /** 完整房间目录，包括已停用座位。用于历史占用核对。 */
    List<SeatView> listSeats(long roomId);

    /** 院系范围在分页前生效。userId 来自已验证会话，匿名调用只可见全校开放的房间。 */
    List<SeatView> activeSeats(SeatSearchQuery query, Long seatId, Long userId, long afterId, int limit);

    List<SeatView> searchSeats(SeatSearchQuery query, String status, Long userId);
}
