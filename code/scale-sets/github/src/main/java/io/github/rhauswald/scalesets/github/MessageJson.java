package io.github.rhauswald.scalesets.github;

import io.github.rhauswald.scalesets.api.JobDetails;
import io.github.rhauswald.scalesets.api.JobMessage;
import io.github.rhauswald.scalesets.api.ScaleSetMessage;

import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// The JSON of a message of a session: of type RunnerScaleSetJobMessages, with the scale set's statistics and a body
// that is a string holding a JSON array of job messages. Job messages of unknown types are left out. Follows
// parseRunnerScaleSetMessageResponse of client.go. Throws StrictJson.AnswerCannotBeReadException.
final class MessageJson {

    private MessageJson() {
    }

    static ScaleSetMessage message(byte[] answer) {
        JsonNode json = StrictJson.oneValue(answer);
        if (json == null) {
            json = StrictJson.JSON.createObjectNode();
        }
        StrictJson.requireObject(json, "message");
        String type = StrictJson.text(json, "messageType");
        if (!type.equals("RunnerScaleSetJobMessages")) {
            throw new StrictJson.AnswerCannotBeReadException("The message is of the unsupported type \"" + type
                    + "\".");
        }
        List<JobMessage.JobAvailable> available = new ArrayList<>();
        List<JobMessage.JobAssigned> assigned = new ArrayList<>();
        List<JobMessage.JobStarted> started = new ArrayList<>();
        List<JobMessage.JobCompleted> completed = new ArrayList<>();
        for (JsonNode job : jobMessages(StrictJson.text(json, "body"))) {
            if (job.isNull()) {
                // Go reads a null job message as one without a type, and leaves it out.
                continue;
            }
            StrictJson.requireObject(job, "job message");
            switch (StrictJson.text(job, "messageType")) {
                case "JobAvailable" -> available.add(new JobMessage.JobAvailable(
                        StrictJson.text(job, "acquireJobUrl"), details(job)));
                case "JobAssigned" -> assigned.add(new JobMessage.JobAssigned(details(job)));
                case "JobStarted" -> started.add(new JobMessage.JobStarted(StrictJson.longNumber(job, "runnerId"),
                        StrictJson.text(job, "runnerName"), details(job)));
                case "JobCompleted" -> completed.add(new JobMessage.JobCompleted(StrictJson.text(job, "result"),
                        StrictJson.longNumber(job, "runnerId"), StrictJson.text(job, "runnerName"), details(job)));
                default -> {
                    // A type this client does not know yet.
                }
            }
        }
        return new ScaleSetMessage(StrictJson.longNumber(json, "messageId"),
                ScaleSetJson.statistics(json, "statistics"), available, assigned, started, completed);
    }

    private static List<JsonNode> jobMessages(String body) {
        if (body.isEmpty()) {
            return List.of();
        }
        JsonNode array = StrictJson.oneValue(body.getBytes(StandardCharsets.UTF_8));
        if (array == null) {
            return List.of();
        }
        if (!array.isArray()) {
            throw new StrictJson.AnswerCannotBeReadException("The body of the message is not a JSON array.");
        }
        List<JsonNode> jobs = new ArrayList<>();
        array.forEach(jobs::add);
        return jobs;
    }

    private static JobDetails details(JsonNode job) {
        List<String> labels = new ArrayList<>();
        for (JsonNode label : StrictJson.array(job, "requestLabels")) {
            if (!label.isString()) {
                throw new StrictJson.AnswerCannotBeReadException("A request label is not a string.");
            }
            labels.add(label.asString());
        }
        return new JobDetails(StrictJson.longNumber(job, "runnerRequestId"), StrictJson.text(job, "repositoryName"),
                StrictJson.text(job, "ownerName"), StrictJson.text(job, "jobId"),
                StrictJson.text(job, "jobWorkflowRef"), StrictJson.text(job, "jobDisplayName"),
                StrictJson.longNumber(job, "workflowRunId"), StrictJson.text(job, "eventName"), labels,
                StrictJson.time(job, "queueTime"), StrictJson.time(job, "scaleSetAssignTime"),
                StrictJson.time(job, "runnerAssignTime"), StrictJson.time(job, "finishTime"));
    }
}
