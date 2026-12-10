package com.oriole.platform.maintenance.error;

import com.oriole.platform.common.core.domain.IBusinessSubject;
import java.util.Locale;

public enum MaintenanceSubject implements IBusinessSubject {
    TICKET;

    @Override
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
