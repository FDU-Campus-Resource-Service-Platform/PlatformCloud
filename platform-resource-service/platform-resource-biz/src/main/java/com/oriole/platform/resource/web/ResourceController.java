package com.oriole.platform.resource.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.resource.error.ResourceError;
import com.oriole.platform.resource.api.ResourceModels.BuildingRequest;
import com.oriole.platform.resource.api.ResourceModels.BuildingView;
import com.oriole.platform.resource.api.ResourceModels.CampusRequest;
import com.oriole.platform.resource.api.ResourceModels.CampusView;
import com.oriole.platform.resource.api.ResourceModels.FloorRequest;
import com.oriole.platform.resource.api.ResourceModels.FloorView;
import com.oriole.platform.resource.api.ResourceModels.RoomRequest;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatRequest;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.resource.api.ResourceModels.StatusRequest;
import com.oriole.platform.resource.service.ResourceService;
import jakarta.validation.Valid;
import java.util.List;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import org.springframework.validation.annotation.Validated;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.beans.factory.annotation.Value;

@Validated
@RestController
@RequestMapping("/api/resources")
public class ResourceController {

    private final ResourceService resourceService;
    private final IdentityAuthorizationClient identityClient;
    private final String bootstrapToken;

    public ResourceController(ResourceService resourceService, IdentityAuthorizationClient identityClient,
            @Value("${resource.bootstrap-token:}") String bootstrapToken) {
        this.resourceService = resourceService;
        this.identityClient = identityClient;
        this.bootstrapToken = bootstrapToken;
    }

    @PostMapping("/internal/bootstrap-campus")
    public R<CampusView> bootstrapCampus(
            @RequestHeader(name = "X-Resource-Bootstrap-Token", required = false) String token) {
        if (!matchesToken(token)) {
            throw new ServiceException(ResourceError.BOOTSTRAP_TOKEN_INVALID);
        }
        if (resourceService.countCampuses() > 0) {
            throw new ServiceException(ResourceError.RESOURCE_BOOTSTRAP_ALREADY_COMPLETED);
        }
        return R.ok(resourceService.createCampus(new CampusRequest("FDU", "复旦大学", "")));
    }

    @GetMapping("/campuses")
    public R<List<CampusView>> listCampuses() {
        return R.ok(resourceService.listCampuses());
    }

    @PostMapping("/campuses")
    public R<CampusView> createCampus(@RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CampusRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.createCampus(request));
    }

    @PatchMapping("/campuses/{campusId}")
    public R<CampusView> updateCampus(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long campusId, @Valid @RequestBody CampusRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.updateCampus(campusId, request));
    }

    @GetMapping("/campuses/{campusId}/buildings")
    public R<List<BuildingView>> listBuildings(@PathVariable long campusId) {
        return R.ok(resourceService.listBuildings(campusId));
    }

    @PostMapping("/campuses/{campusId}/buildings")
    public R<BuildingView> createBuilding(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long campusId, @Valid @RequestBody BuildingRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.createBuilding(campusId, request));
    }

    @GetMapping("/buildings/{buildingId}/floors")
    public R<List<FloorView>> listFloors(@PathVariable long buildingId) {
        return R.ok(resourceService.listFloors(buildingId));
    }

    @PostMapping("/buildings/{buildingId}/floors")
    public R<FloorView> createFloor(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long buildingId, @Valid @RequestBody FloorRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.createFloor(buildingId, request));
    }

    @GetMapping("/floors/{floorId}/rooms")
    public R<List<RoomView>> listRooms(@PathVariable long floorId) {
        return R.ok(resourceService.listRooms(floorId));
    }

    @PostMapping("/floors/{floorId}/rooms")
    public R<RoomView> createRoom(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long floorId, @Valid @RequestBody RoomRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.createRoom(floorId, request));
    }

    @GetMapping("/rooms/{roomId}/seats")
    public R<List<SeatView>> listSeats(@PathVariable long roomId) {
        return R.ok(resourceService.listSeats(roomId));
    }

    @GetMapping("/rooms/{roomId}")
    public R<RoomView> getRoom(@PathVariable long roomId) {
        return R.ok(resourceService.getRoom(roomId));
    }

    @PostMapping("/rooms/{roomId}/seats")
    public R<SeatView> createSeat(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roomId, @Valid @RequestBody SeatRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.createSeat(roomId, request));
    }

    @GetMapping("/seats/active")
    public R<List<SeatView>> activeSeats(@RequestParam("campusId") long campusId,
            @RequestParam(value = "buildingId", required = false) Long buildingId,
            @RequestParam(value = "floorId", required = false) Long floorId,
            @RequestParam(value = "roomId", required = false) Long roomId,
            @RequestParam(value = "seatType", required = false) String seatType,
            @RequestParam(value = "seatId", required = false) Long seatId,
            @RequestParam("afterId") long afterId, @RequestParam("limit") int limit) {
        if (afterId < 0 || limit < 1 || limit > 101) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        return R.ok(resourceService.activeSeats(campusId, buildingId, floorId, roomId, seatType, seatId, afterId, limit));
    }

    @GetMapping("/seats/search")
    public R<List<SeatView>> searchSeats(@RequestParam long campusId,
            @RequestParam(required = false) Long buildingId, @RequestParam(required = false) Long floorId,
            @RequestParam(required = false) Long roomId, @RequestParam(required = false) String seatType,
            @RequestParam(required = false) String status) {
        return R.ok(resourceService.searchSeats(campusId, buildingId, floorId, roomId, seatType, status));
    }

    @PatchMapping("/seats/{seatId}/master-status")
    public R<SeatView> updateSeatMasterStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long seatId, @Valid @RequestBody StatusRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.updateSeatStatus(seatId, request));
    }

    @PatchMapping("/rooms/{roomId}/status")
    public R<RoomView> updateRoomStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roomId, @Valid @RequestBody StatusRequest request) {
        requirePermission(authorization, "resource:admin");
        return R.ok(resourceService.updateRoomStatus(roomId, request));
    }

    private void requirePermission(String authorization, String permission) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        InternalAuthorizationResponse result = identityClient.authorize(authorization, permission);
        if (!result.permitted()) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
    }

    private boolean matchesToken(String token) {
        return !bootstrapToken.isBlank() && token != null && java.security.MessageDigest.isEqual(
                bootstrapToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
