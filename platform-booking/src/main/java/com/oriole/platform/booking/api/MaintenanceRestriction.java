package com.oriole.platform.booking.api;

/** 仅维护一张维修工单的整室限制。版本按同一工单递增，解除也保留版本。 */
public interface MaintenanceRestriction {

    record Change(long roomId, long ticketId, long version, boolean blocked) {
        public Change {
            if (roomId <= 0 || ticketId <= 0 || version <= 0) {
                throw new IllegalArgumentException("Room, ticket and version must be positive");
            }
        }
    }

    /** 重放相同记录或较旧版本没有副作用。同一工单不得变更房间或改写同版本内容。 */
    void apply(Change change);
}
