package com.oriole.platform.resource.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.OrganizationDirectory;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceChange;
import com.oriole.platform.resource.api.ResourceModels.BuildingRequest;
import com.oriole.platform.resource.api.ResourceModels.BuildingView;
import com.oriole.platform.resource.api.ResourceModels.CampusRequest;
import com.oriole.platform.resource.api.ResourceModels.CampusView;
import com.oriole.platform.resource.api.ResourceModels.FloorRequest;
import com.oriole.platform.resource.api.ResourceModels.FloorView;
import com.oriole.platform.resource.api.ResourceModels.RoomRequest;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatRequest;
import com.oriole.platform.resource.api.ResourceModels.SeatLocation;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.resource.api.ResourceModels.StatusRequest;
import com.oriole.platform.resource.domain.Building;
import com.oriole.platform.resource.domain.Campus;
import com.oriole.platform.resource.domain.Floor;
import com.oriole.platform.resource.domain.Room;
import com.oriole.platform.resource.domain.Seat;
import com.oriole.platform.resource.error.ResourceError;
import com.oriole.platform.resource.repository.BuildingMapper;
import com.oriole.platform.resource.repository.CampusMapper;
import com.oriole.platform.resource.repository.FloorMapper;
import com.oriole.platform.resource.repository.RoomMapper;
import com.oriole.platform.resource.repository.SeatMapper;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ResourceService implements ResourceCatalog {

    private final CampusMapper campusMapper;
    private final BuildingMapper buildingMapper;
    private final FloorMapper floorMapper;
    private final RoomMapper roomMapper;
    private final SeatMapper seatMapper;

    private final OrganizationDirectory directory;
    private final ApplicationEventPublisher events;

    @Override
    public List<CampusView> listCampuses() {
        return campusMapper.selectList(new QueryWrapper<Campus>().orderByAsc("id"))
                .stream().map(this::toCampusView).toList();
    }

    public long countCampuses() {
        return campusMapper.countCampuses();
    }

    @Transactional
    public CampusView createCampus(Long actorId, CampusRequest request) {
        if (campusMapper.selectCount(new QueryWrapper<Campus>().eq("code", request.code())) > 0) {
            throw new ServiceException(ResourceError.CAMPUS_CODE_EXISTS);
        }
        Campus campus = new Campus();
        campus.setCode(request.code());
        campus.setName(request.name());
        campus.setAddress(request.address());
        campus.setStatus("ACTIVE");
        campusMapper.insert(campus);
        events.publishEvent(new ResourceChange(actorId, "CAMPUS_CREATED", "CAMPUS", campus.getId()));
        return toCampusView(campus);
    }

    @Transactional
    public CampusView updateCampus(long actorId, long campusId, CampusRequest request) {
        Campus campus = requireCampus(campusId);
        campus.setCode(request.code());
        campus.setName(request.name());
        campus.setAddress(request.address());
        campusMapper.updateById(campus);
        events.publishEvent(new ResourceChange(actorId, "CAMPUS_UPDATED", "CAMPUS", campus.getId()));
        return toCampusView(campus);
    }

    @Override
    public List<BuildingView> listBuildings(long campusId) {
        requireCampus(campusId);
        return buildingMapper.selectList(new QueryWrapper<Building>().eq("campus_id", campusId).orderByAsc("id"))
                .stream().map(this::toBuildingView).toList();
    }

    @Transactional
    public BuildingView createBuilding(long actorId, long campusId, BuildingRequest request) {
        requireCampus(campusId);
        if (buildingMapper.selectCount(new QueryWrapper<Building>().eq("campus_id", campusId)
                .eq("code", request.code())) > 0) {
            throw new ServiceException(ResourceError.BUILDING_CODE_EXISTS);
        }
        Building building = new Building();
        building.setCampusId(campusId);
        building.setCode(request.code());
        building.setName(request.name());
        building.setStatus("ACTIVE");
        buildingMapper.insert(building);
        events.publishEvent(new ResourceChange(actorId, "BUILDING_CREATED", "BUILDING", building.getId()));
        return toBuildingView(building);
    }

    @Override
    public List<FloorView> listFloors(long buildingId) {
        requireBuilding(buildingId);
        return floorMapper.selectList(new QueryWrapper<Floor>().eq("building_id", buildingId)
                .orderByAsc("sort_order").orderByAsc("id")).stream().map(this::toFloorView).toList();
    }

    @Transactional
    public FloorView createFloor(long actorId, long buildingId, FloorRequest request) {
        requireBuilding(buildingId);
        if (floorMapper.selectCount(new QueryWrapper<Floor>().eq("building_id", buildingId)
                .eq("code", request.code())) > 0) {
            throw new ServiceException(ResourceError.FLOOR_CODE_EXISTS);
        }
        Floor floor = new Floor();
        floor.setBuildingId(buildingId);
        floor.setCode(request.code());
        floor.setName(request.name());
        floor.setSortOrder(request.sortOrder());
        floorMapper.insert(floor);
        events.publishEvent(new ResourceChange(actorId, "FLOOR_CREATED", "FLOOR", floor.getId()));
        return toFloorView(floor);
    }

    @Override
    public List<RoomView> listRooms(long floorId) {
        requireFloor(floorId);
        return roomMapper.selectList(new QueryWrapper<Room>().eq("floor_id", floorId).orderByAsc("id"))
                .stream().map(this::toRoomView).toList();
    }

    @Transactional
    public RoomView createRoom(long actorId, long floorId, RoomRequest request) {
        requireFloor(floorId);
        if (roomMapper.selectCount(new QueryWrapper<Room>().eq("floor_id", floorId)
                .eq("code", request.code())) > 0) {
            throw new ServiceException(ResourceError.ROOM_CODE_EXISTS);
        }
        Room room = new Room();
        room.setFloorId(floorId);
        if (request.organizationId() != null) {
            directory.getOrganization(request.organizationId());
            room.setOrganizationId(request.organizationId());
        }
        room.setCode(request.code());
        room.setName(request.name());
        room.setRoomType(request.roomType());
        room.setStatus("ACTIVE");
        roomMapper.insert(room);
        events.publishEvent(new ResourceChange(actorId, "ROOM_CREATED", "ROOM", room.getId()));
        return toRoomView(room);
    }

    @Override
    public RoomView getRoom(long roomId) {
        return toRoomView(requireRoom(roomId));
    }

    @Override
    @Transactional
    public boolean lockBookableRoom(long roomId, Long floorId, Long applicantId) {
        if (floorId != null) {
            requireFloor(floorId);
        }
        Room room = roomMapper.lockActiveRoom(roomId);
        if (room == null || (floorId != null && !floorId.equals(room.getFloorId()))) {
            return false;
        }
        Long organizationId = room.getOrganizationId();
        return organizationId == null
                || (applicantId != null && directory.lockActiveMembership(applicantId, organizationId));
    }

    @Transactional
    public RoomView setRoomOrganization(long actorId, long roomId, Long organizationId) {
        requireRoom(roomId);
        if (organizationId != null) {
            directory.getOrganization(organizationId);
        }
        roomMapper.setOrganization(roomId, organizationId);
        events.publishEvent(new ResourceChange(actorId, "ROOM_ORGANIZATION_CHANGED", "ROOM", roomId));
        return getRoom(roomId);
    }

    @Override
    public List<SeatLocation> locations(List<Long> ids) {
        if (ids.size() > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_ABOVE_UPPER_BOUND);
        }
        return ids.isEmpty() ? List.of() : seatMapper.locations(ids);
    }

    @Override
    public Optional<Long> roomIdOfSeat(long seatId) {
        return Optional.ofNullable(seatMapper.roomIdOfSeat(seatId));
    }

    @Override
    public List<SeatView> listSeats(long roomId) {
        requireRoom(roomId);
        return seatMapper.selectList(new QueryWrapper<Seat>().eq("room_id", roomId).orderByAsc("id"))
                .stream().map(this::toSeatView).toList();
    }

    @Override
    public List<SeatView> activeSeats(SeatSearchQuery query, Long seatId, Long userId, long afterId, int limit) {
        if (afterId < 0 || limit < 1 || limit > 101) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        return findSeats(query, "ACTIVE", userId, seatId, afterId, limit);
    }

    @Override
    public List<SeatView> searchSeats(SeatSearchQuery query, String status, Long userId) {
        requireCampus(query.campusId());
        return findSeats(query, status, userId, null, null, null);
    }

    private List<SeatView> findSeats(SeatSearchQuery query, String status, Long userId, Long seatId,
            Long afterId, Integer limit) {
        String feature = query.feature();
        if (feature != null && (feature.isBlank() || feature.length() > 64 || feature.contains(","))) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        var memberships = userId == null ? List.<Long>of() : directory.organizationIds(userId);
        return seatMapper.searchSeats(query, status, seatId, memberships, afterId, limit)
                .stream().map(this::toSeatView).toList();
    }

    @Transactional
    public SeatView createSeat(long actorId, long roomId, SeatRequest request) {
        requireRoom(roomId);
        if (seatMapper.selectCount(new QueryWrapper<Seat>().eq("room_id", roomId)
                .eq("code", request.code())) > 0) {
            throw new ServiceException(ResourceError.SEAT_CODE_EXISTS);
        }
        Seat seat = new Seat();
        seat.setRoomId(roomId);
        seat.setCode(request.code());
        seat.setName(request.name());
        seat.setSeatType(request.seatType());
        String features = request.features() == null ? "" : String.join(",",
                request.features().stream().map(String::strip).distinct().toList());
        if (features.length() > 1024) {
            throw new ServiceException(CommonError.REQUEST_PARAM_ABOVE_UPPER_BOUND);
        }
        seat.setFeatures(features);
        seat.setStatus("ACTIVE");
        seatMapper.insert(seat);
        events.publishEvent(new ResourceChange(actorId, "SEAT_CREATED", "SEAT", seat.getId()));
        return toSeatView(seat);
    }

    @Transactional
    public SeatView updateSeatStatus(long actorId, long seatId, StatusRequest request) {
        Seat seat = requireSeat(seatId);
        if (!Set.of("ACTIVE", "INACTIVE").contains(request.status())) {
            throw new ServiceException(ResourceError.INVALID_SEAT_MASTER_STATUS);
        }
        seat.setStatus(request.status());
        seatMapper.updateById(seat);
        events.publishEvent(new ResourceChange(actorId, "SEAT_STATUS_CHANGED", "SEAT", seat.getId()));
        return toSeatView(seat);
    }

    @Transactional
    public RoomView updateRoomStatus(long actorId, long roomId, StatusRequest request) {
        Room room = requireRoom(roomId);
        if (!Set.of("ACTIVE", "INACTIVE").contains(request.status())) {
            throw new ServiceException(ResourceError.INVALID_ROOM_STATUS);
        }
        room.setStatus(request.status());
        roomMapper.setStatus(roomId, request.status());
        events.publishEvent(new ResourceChange(actorId, "ROOM_STATUS_CHANGED", "ROOM", room.getId()));
        return toRoomView(room);
    }

    private Campus requireCampus(long id) {
        Campus campus = campusMapper.selectById(id);
        if (campus == null) throw new ServiceException(ResourceError.CAMPUS_NOT_FOUND);
        return campus;
    }

    private Building requireBuilding(long id) {
        Building building = buildingMapper.selectById(id);
        if (building == null) throw new ServiceException(ResourceError.BUILDING_NOT_FOUND);
        return building;
    }

    private Floor requireFloor(long id) {
        Floor floor = floorMapper.selectById(id);
        if (floor == null) throw new ServiceException(ResourceError.FLOOR_NOT_FOUND);
        return floor;
    }

    private Room requireRoom(long id) {
        Room room = roomMapper.selectById(id);
        if (room == null) throw new ServiceException(ResourceError.ROOM_NOT_FOUND);
        return room;
    }

    private Seat requireSeat(long id) {
        Seat seat = seatMapper.selectById(id);
        if (seat == null) throw new ServiceException(ResourceError.SEAT_NOT_FOUND);
        return seat;
    }

    private CampusView toCampusView(Campus campus) {
        return new CampusView(campus.getId(), campus.getCode(), campus.getName(), campus.getAddress(),
                campus.getStatus(), campus.getCreatedAt());
    }

    private BuildingView toBuildingView(Building building) {
        return new BuildingView(building.getId(), building.getCampusId(), building.getCode(), building.getName(),
                building.getStatus());
    }

    private FloorView toFloorView(Floor floor) {
        return new FloorView(floor.getId(), floor.getBuildingId(), floor.getCode(), floor.getName(), floor.getSortOrder());
    }

    private RoomView toRoomView(Room room) {
        return new RoomView(room.getId(), room.getFloorId(), room.getCode(), room.getName(), room.getRoomType(),
                room.getStatus(), room.getOrganizationId());
    }

    private SeatView toSeatView(Seat seat) {
        List<String> features = seat.getFeatures() == null || seat.getFeatures().isBlank()
                ? List.of() : List.of(seat.getFeatures().split(","));
        return new SeatView(seat.getId(), seat.getRoomId(), seat.getCode(), seat.getName(), seat.getSeatType(),
                features, seat.getStatus());
    }
}
