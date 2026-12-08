package ch.admin.bit.jeap.deploymentlog.web.api.docs;

class JiraProjectNotFoundException extends Exception {

    JiraProjectNotFoundException(String projectKey) {
        super("No deployment names an issue of the Jira project " + projectKey);
    }
}
