package com.oriole.platform.resource.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.resource.api.ResourceModels.BuildingRequest;
import com.oriole.platform.resource.api.ResourceModels.BuildingView;
import com.oriole.platform.resource.api.ResourceModels.CampusRequest;
import com.oriole.platform.resource.api.ResourceModels.CampusView;
import com.oriole.platform.resource.api.ResourceModels.FloorRequest;
import com.oriole.platform.resource.api.ResourceModels.FloorView;
import com.oriole.platform.resource.api.ResourceModels.RoomOrganizationRequest;
import com.oriole.platform.resource.api.ResourceModels.RoomRequest;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatRequest;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.resource.api.ResourceModels.StatusRequest;
import com.oriole.platform.resource.error.ResourceError;
import com.oriole.platform.resource.service.ResourceService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/resources")
public class ResourceController {

    private final ResourceService resourceService;
    private final IdentityAccess identityClient;
    private final String bootstrapToken;

    public ResourceController(ResourceService resourceService, IdentityAccess identityClient,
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
        return R.ok(resourceService.createCampus(null, new CampusRequest("FDU", "复旦大学", "")));
    }

    @GetMapping("/campuses")
    public R<List<CampusView>> listCampuses() {
        return R.ok(resourceService.listCampuses());
    }

    @PostMapping("/campuses")
    public R<CampusView> createCampus(@RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CampusRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.createCampus(actorId, request));
    }

    @PatchMapping("/campuses/{campusId}")
    public R<CampusView> updateCampus(@RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long campusId, @Valid @RequestBody CampusRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.updateCampus(actorId, campusId, request));
    }

    @GetMapping("/campuses/{campusId}/buildings")
    public R<List<BuildingView>> listBuildings(@PathVariable long campusId) {
        return R.ok(resourceService.listBuildings(campusId));
    }

    @PostMapping("/campuses/{campusId}/buildings")
    public R<BuildingView> createBuilding(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long campusId, @Valid @RequestBody BuildingRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.createBuilding(actorId, campusId, request));
    }

    @GetMapping("/buildings/{buildingId}/floors")
    public R<List<FloorView>> listFloors(@PathVariable long buildingId) {
        return R.ok(resourceService.listFloors(buildingId));
    }

    @PostMapping("/buildings/{buildingId}/floors")
    public R<FloorView> createFloor(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long buildingId, @Valid @RequestBody FloorRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.createFloor(actorId, buildingId, request));
    }

    @GetMapping("/floors/{floorId}/rooms")
    public R<List<RoomView>> listRooms(@PathVariable long floorId) {
        return R.ok(resourceService.listRooms(floorId));
    }

    @PostMapping("/floors/{floorId}/rooms")
    public R<RoomView> createRoom(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long floorId, @Valid @RequestBody RoomRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.createRoom(actorId, floorId, request));
    }

    @GetMapping("/rooms/{roomId}")
    public R<RoomView> getRoom(@PathVariable long roomId) {
        return R.ok(resourceService.getRoom(roomId));
    }

    @PutMapping("/rooms/{roomId}/organization")
    public R<RoomView> setRoomOrganization(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roomId, @Valid @RequestBody RoomOrganizationRequest request) {
        return R.ok(resourceService.setRoomOrganization(requireAdmin(authorization), roomId, request.organizationId()));
    }

    @DeleteMapping("/rooms/{roomId}/organization")
    public R<RoomView> clearRoomOrganization(
            @RequestHeader(name = "Authorization", required = false) String authorization, @PathVariable long roomId) {
        return R.ok(resourceService.setRoomOrganization(requireAdmin(authorization), roomId, null));
    }

    @GetMapping("/rooms/{roomId}/seats")
    public R<List<SeatView>> listSeats(@PathVariable long roomId) {
        return R.ok(resourceService.listSeats(roomId));
    }

    @PostMapping("/rooms/{roomId}/seats")
    public R<SeatView> createSeat(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roomId, @Valid @RequestBody SeatRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.createSeat(actorId, roomId, request));
    }

    @GetMapping("/seats/active")
    public R<List<SeatView>> activeSeats(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam long campusId, @RequestParam(required = false) String feature,
            @RequestParam(value = "buildingId", required = false) Long buildingId,
            @RequestParam(value = "floorId", required = false) Long floorId,
            @RequestParam(value = "roomId", required = false) Long roomId,
            @RequestParam(value = "seatType", required = false) String seatType,
            @RequestParam(value = "seatId", required = false) Long seatId,
            @RequestParam("afterId") long afterId, @RequestParam("limit") int limit) {
        var query = new SeatSearchQuery(campusId, buildingId, floorId, roomId, seatType, feature);
        return R.ok(resourceService.activeSeats(query, seatId, viewer(authorization), afterId, limit));
    }

    @GetMapping("/seats/search")
    public R<List<SeatView>> searchSeats(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam long campusId, @RequestParam(required = false) String feature,
            @RequestParam(required = false) Long buildingId, @RequestParam(required = false) Long floorId,
            @RequestParam(required = false) Long roomId, @RequestParam(required = false) String seatType,
            @RequestParam(required = false) String status) {
        var query = new SeatSearchQuery(campusId, buildingId, floorId, roomId, seatType, feature);
        return R.ok(resourceService.searchSeats(query, status, viewer(authorization)));
    }

    @PatchMapping("/seats/{seatId}/master-status")
    public R<SeatView> updateSeatMasterStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long seatId, @Valid @RequestBody StatusRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.updateSeatStatus(actorId, seatId, request));
    }

    @PatchMapping("/rooms/{roomId}/status")
    public R<RoomView> updateRoomStatus(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roomId, @Valid @RequestBody StatusRequest request) {
        long actorId = requireAdmin(authorization);
        return R.ok(resourceService.updateRoomStatus(actorId, roomId, request));
    }

    private Long viewer(String authorization) {
        return authorization == null ? null : identityClient.currentUser(authorization).id();
    }

    private long requireAdmin(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        InternalAuthorizationResponse result = identityClient.authorize(authorization, "resource:admin");
        if (!result.permitted() || result.userId() <= 0) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return result.userId();
    }

    private boolean matchesToken(String token) {
        return !bootstrapToken.isBlank() && token != null && java.security.MessageDigest.isEqual(
                bootstrapToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
