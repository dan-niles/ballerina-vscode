import ballerina/http;
import ballerina/workflow;
import ballerina/workflow.management;

service /claimTasks on new http:Listener(8081) {
    resource function post tasks/[string taskId]/complete(@http:Payload json decision,
            @http:Header {name: "x-user-role"} string callerRole) returns http:Ok|http:NotFound|error {
        management:HumanTaskInfo|error task = management:getHumanTaskInfo(taskId);
        if task is error || task.taskName != "claimAgent.managerApproval"
                || claimAgent.getStatus(task.parentWorkflowId) is workflow:InstanceNotFoundError {
            return http:NOT_FOUND;
        }
        check management:completeHumanTask(taskId, decision, [callerRole]);
        return http:OK;
    }

    resource function get [string instanceId]/tasks() returns string[]|http:NotFound|error {
        if claimAgent.getStatus(instanceId) is workflow:InstanceNotFoundError {
            return http:NOT_FOUND;
        }
        management:HumanTaskGroup[] pending = check management:listPendingHumanTasks(instanceId);
        return from management:HumanTaskGroup item in pending
            where item.taskName == "claimAgent.managerApproval"
            from string id in item.taskIds
            select id;
    }

    resource function post reviews/[string reviewId]/decision(@http:Payload management:ReviewDecision decision,
            @http:Header {name: "x-user-role"} string callerRole) returns http:Ok|http:NotFound|error {
        management:ReviewActivityInfo|error review = management:getReviewActivityInfo(reviewId);
        if review is error || review.activityName != "claimAgent.executePayment"
                || claimAgent.getStatus(review.parentWorkflowId) is workflow:InstanceNotFoundError {
            return http:NOT_FOUND;
        }
        check management:completeReviewActivity(reviewId, decision, [callerRole]);
        return http:OK;
    }

    // claimAgent declares no "release" task (paymentAgent does), so this handler serves no claimAgent lane.
    resource function post other/[string taskId]/complete(@http:Payload json decision) returns error? {
        management:HumanTaskInfo task = check management:getHumanTaskInfo(taskId);
        if task.taskName == "claimAgent.release" && claimAgent.getStatus(task.parentWorkflowId) is workflow:InstanceStatus {
            check management:completeHumanTask(taskId, decision);
        }
    }
}
