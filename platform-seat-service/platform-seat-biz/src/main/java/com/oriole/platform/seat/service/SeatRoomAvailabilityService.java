package com.oriole.platform.seat.service;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import com.oriole.platform.seat.domain.SeatRoomAvailabilityBlock;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.repository.SeatRoomAvailabilityBlockMapper;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeatRoomAvailabilityService {

    private final SeatRoomAvailabilityBlockMapper blocks;
    private final ResourceCatalogClient catalog;

    public SeatRoomAvailabilityService(SeatRoomAvailabilityBlockMapper blocks, ResourceCatalogClient catalog) {
        this.blocks = blocks;
        this.catalog = catalog;
    }

    @Transactional
    public void setBlock(RoomAvailabilityBlockRequest request) {
        R<RoomView> roomResponse = catalog.getRoom(request.roomId());
        if (roomResponse == null || roomResponse.code() == null) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        if (!Integer.valueOf(200).equals(roomResponse.code()) || roomResponse.data() == null
                || !request.roomId().equals(roomResponse.data().id())) {
            throw new ServiceException(SeatError.ROOM_NOT_FOUND);
        }

        blocks.ensureRoomLock(request.roomId());
        blocks.lockRoom(request.roomId());
        SeatRoomAvailabilityBlock current = blocks.findBySourceForUpdate(request.sourceType(), request.sourceId());
        if (current != null && request.version() < current.getVersion()) {
            return;
        }
        if (current != null && !request.roomId().equals(current.getRoomId())) {
            throw new ServiceException(SeatError.BLOCK_VERSION_CONFLICT);
        }
        if (current != null && request.version().equals(current.getVersion())) {
            if (request.blocked().equals(current.getBlocked())) {
                return;
            }
            throw new ServiceException(SeatError.BLOCK_VERSION_CONFLICT);
        }

        if (current == null) {
            SeatRoomAvailabilityBlock block = new SeatRoomAvailabilityBlock();
            block.setRoomId(request.roomId());
            block.setSourceType(request.sourceType());
            block.setSourceId(request.sourceId());
            block.setVersion(request.version());
            block.setBlocked(request.blocked());
            blocks.insert(block);
            return;
        }
        current.setVersion(request.version());
        current.setBlocked(request.blocked());
        blocks.update(current);
    }

    public Set<Long> blockedRoomIds(List<Long> roomIds) {
        if (roomIds == null || roomIds.isEmpty()) {
            return Set.of();
        }
        return blocks.findBlockedRoomIds(roomIds.stream().distinct().toList());
    }

    public void lockRoomAndRejectIfBlocked(long roomId) {
        blocks.ensureRoomLock(roomId);
        blocks.lockRoom(roomId);
        if (blocks.countActiveBlocks(roomId) > 0) {
            throw new ServiceException(SeatError.ROOM_BLOCKED);
        }
    }
}
