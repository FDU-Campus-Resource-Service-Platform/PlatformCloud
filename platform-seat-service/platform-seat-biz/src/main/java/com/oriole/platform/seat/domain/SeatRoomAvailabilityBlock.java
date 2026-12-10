package com.oriole.platform.seat.domain;

import lombok.Data;

@Data
public class SeatRoomAvailabilityBlock {
    private Long id;
    private Long roomId;
    private String sourceType;
    private String sourceId;
    private Long version;
    private Boolean blocked;
}
