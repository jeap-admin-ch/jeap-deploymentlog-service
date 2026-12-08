package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import java.time.LocalDate;

class DeploymentDayNotFoundException extends Exception {

    DeploymentDayNotFoundException(LocalDate day) {
        super("No deployment started on " + day);
    }
}
