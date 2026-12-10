package com.oriole.platform.resource.api;

import com.oriole.platform.common.api.R;
import com.oriole.platform.resource.api.ResourceModels.BuildingView;
import com.oriole.platform.resource.api.ResourceModels.CampusView;
import com.oriole.platform.resource.api.ResourceModels.FloorView;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "platform-resource-service", url = "${resource.service-url:}")
public interface ResourceCatalogClient {

    @GetMapping("/api/resources/campuses")
    R<List<CampusView>> listCampuses();

    @GetMapping("/api/resources/campuses/{campusId}/buildings")
    R<List<BuildingView>> listBuildings(@PathVariable("campusId") long campusId);

    @GetMapping("/api/resources/buildings/{buildingId}/floors")
    R<List<FloorView>> listFloors(@PathVariable("buildingId") long buildingId);

    @GetMapping("/api/resources/floors/{floorId}/rooms")
    R<List<RoomView>> listRooms(@PathVariable("floorId") long floorId);

    @GetMapping("/api/resources/rooms/{roomId}/seats")
    R<List<SeatView>> listSeats(@PathVariable("roomId") long roomId);

    @GetMapping("/api/resources/seats/active")
    R<List<SeatView>> activeSeats(@RequestParam("campusId") long campusId,
            @RequestParam(value = "buildingId", required = false) Long buildingId,
            @RequestParam(value = "floorId", required = false) Long floorId,
            @RequestParam(value = "roomId", required = false) Long roomId,
            @RequestParam(value = "seatType", required = false) String seatType,
            @RequestParam(value = "seatId", required = false) Long seatId,
            @RequestParam("afterId") long afterId, @RequestParam("limit") int limit);

    @GetMapping("/api/resources/rooms/{roomId}")
    R<RoomView> getRoom(@PathVariable("roomId") long roomId);

    @GetMapping("/api/resources/seats/search")
    R<List<SeatView>> searchSeats(@RequestParam("campusId") long campusId,
            @RequestParam(value = "buildingId", required = false) Long buildingId,
            @RequestParam(value = "floorId", required = false) Long floorId,
            @RequestParam(value = "roomId", required = false) Long roomId,
            @RequestParam(value = "seatType", required = false) String seatType,
            @RequestParam(value = "status", required = false) String status);
}
