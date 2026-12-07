/*
 *  Copyright (c) 2026, WSO2 LLC. (http://www.wso2.com)
 *
 *  WSO2 LLC. licenses this file to you under the Apache License,
 *  Version 2.0 (the "License"); you may not use this file except
 *  in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing,
 *  software distributed under the License is distributed on an
 *  "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 *  KIND, either express or implied.  See the License for the
 *  specific language governing permissions and limitations
 *  under the License.
 */

package io.ballerina.servicemodelgenerator.extension.builder.service.agent;

import io.ballerina.servicemodelgenerator.extension.connector.SchemaDrivenSourceGenerator.HandlerParameter;
import io.ballerina.servicemodelgenerator.extension.model.Function;
import io.ballerina.servicemodelgenerator.extension.model.PropertyType;
import io.ballerina.servicemodelgenerator.extension.model.Value;
import io.ballerina.servicemodelgenerator.extension.validation.GenerationRefusedException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.ballerina.servicemodelgenerator.extension.util.Constants.NEW_LINE;

/**
 * The HTTP resources that complete a durable agent's human task or decide one of its tool reviews: a complete
 * endpoint that checks the task belongs to the agent, and an optional endpoint listing a run's pending tasks.
 *
 * @since 1.9.0
 */
final class DurableTaskResources {

    static final String CALLER_ROLE_HEADER = "callerRoleHeader";
    static final String ADD_LIST = "addListEndpoint";
    static final String HUMAN_TASK_PREFIX = "humanTask:";
    static final String REVIEW_PREFIX = "review:";

    private static final String DEFAULT_ROLE_HEADER = "x-user-role";
    private static final String ROLE_VARIABLE = "callerRole";
    private static final String DEFAULT_PAYLOAD_NAME = "decision";

    // What differs between a human task and a tool review: the management API and the record field naming it.
    private record Kind(String infoType, String getInfo, String nameField, String complete, String noun,
                        String listType, String list, String listPath, String listSelect, String defaultIdName,
                        String defaultPath, String defaultPayload) {
    }

    private static final Kind HUMAN_TASK = new Kind("management:HumanTaskInfo", "management:getHumanTaskInfo",
            "taskName", "management:completeHumanTask", "task", "management:HumanTaskGroup",
            "management:listPendingHumanTasks", "tasks",
            "where item.taskName == \"%s\"" + NEW_LINE + "from string id in item.taskIds" + NEW_LINE + "select id",
            "taskId", "tasks/[string taskId]/complete", "json decision");
    private static final Kind REVIEW = new Kind("management:ReviewActivityInfo", "management:getReviewActivityInfo",
            "activityName", "management:completeReviewActivity", "review", "management:ReviewActivitySummary",
            "management:listPendingReviewActivities", "reviews",
            "where item.activityName == \"%s\"" + NEW_LINE + "select item.taskId",
            "reviewId", "reviews/[string reviewId]/decision", "management:ReviewDecision decision");

    private DurableTaskResources() {
    }

    static Map<String, Value> fields(String agentTask) {
        boolean review = agentTask.startsWith(REVIEW_PREFIX);
        String name = nameOf(agentTask);
        Map<String, Value> fields = new LinkedHashMap<>();
        fields.put(CALLER_ROLE_HEADER, new Value.ValueBuilder()
                .metadata("Caller Role Header",
                        "The header that carries the caller's role, checked against the "
                                + (review ? "Reviewer Roles." : "task's User Roles."))
                .types(List.of(PropertyType.types(Value.FieldType.TEXT, "string")))
                .enabled(true)
                .editable(true)
                .optional(false)
                .value(DEFAULT_ROLE_HEADER)
                .build());
        fields.put(ADD_LIST, new Value.ValueBuilder()
                .metadata("Add List Endpoint", "Adds a GET endpoint that lists a run's pending " + name + " "
                        + (review ? "reviews" : "tasks") + ".")
                .types(List.of(PropertyType.types(Value.FieldType.FLAG, "boolean")))
                .enabled(true)
                .editable(true)
                .optional(true)
                .value("true")
                .build());
        return fields;
    }

    /** The complete endpoint, first, and the list endpoint when the form asks for it. */
    static List<DurableHttpResources.Resource> resources(AgentTriggerContext context, String method, String path,
                                                         String parameters, Function shaped) {
        String agentTask = context.formValue(AgentTriggerContext.AGENT_TASK_PROPERTY);
        Kind kind = agentTask.startsWith(REVIEW_PREFIX) ? REVIEW : HUMAN_TASK;
        // The runtime names a task after its agent: "expenseAgent.managerApproval".
        String name = context.agentVarName() + "." + nameOf(agentTask);
        String idVar = taskIdVariable(shaped, kind);
        String header = roleHeader(context);
        String signatureParams = DurableHttpResources.withParameter(parameters,
                "@http:Header {name: \"" + header + "\"} string " + ROLE_VARIABLE);
        String payload = payloadName(shaped);
        List<DurableHttpResources.Resource> resources = new ArrayList<>();
        resources.add(new DurableHttpResources.Resource(method + "#" + path, completeEndpoint(context.agentVarName(),
                kind, name, method, path, signatureParams, idVar, payload)));
        if (Boolean.parseBoolean(context.formValue(ADD_LIST))) {
            String listPath = "[string " + DurableHttpResources.INSTANCE_ID + "]/" + kind.listPath();
            resources.add(new DurableHttpResources.Resource("get#" + listPath,
                    listEndpoint(context.agentVarName(), kind, name, listPath)));
        }
        return resources;
    }

    static String defaultPath(String agentTask) {
        return (agentTask.startsWith(REVIEW_PREFIX) ? REVIEW : HUMAN_TASK).defaultPath();
    }

    static String defaultParameters(String agentTask) {
        return "(@http:Payload " + (agentTask.startsWith(REVIEW_PREFIX) ? REVIEW : HUMAN_TASK).defaultPayload() + ")";
    }

    private static String completeEndpoint(String agent, Kind kind, String name, String method, String path,
                                           String parameters, String idVar, String payload) {
        String record = kind.noun();
        String result = "review".equals(record) ? "decided" : "completed";
        return "resource function " + method + " " + path + parameters
                + " returns http:Ok|http:BadRequest|http:Forbidden|http:NotFound|error {" + NEW_LINE
                + "    " + kind.infoType() + "|error " + record + " = " + kind.getInfo() + "(" + idVar + ");"
                + NEW_LINE
                + "    if " + record + " is error || " + record + "." + kind.nameField() + " != \"" + name + "\""
                + NEW_LINE
                + "            || " + agent + ".getStatus(" + record + ".parentWorkflowId) is "
                + "workflow:InstanceNotFoundError {" + NEW_LINE
                + "        return http:NOT_FOUND;" + NEW_LINE
                + "    }" + NEW_LINE
                + "    error? " + result + " = " + kind.complete() + "(" + idVar + ", " + payload + ", ["
                + ROLE_VARIABLE + "]);" + NEW_LINE
                + "    if " + result + " is management:Error {" + NEW_LINE
                + "        match management:errorCodeOf(" + result + ") {" + NEW_LINE
                + "            management:ACCESS_DENIED => {" + NEW_LINE
                + "                return http:FORBIDDEN;" + NEW_LINE
                + "            }" + NEW_LINE
                + "            management:INVALID_PAYLOAD => {" + NEW_LINE
                + "                return <http:BadRequest>{body: " + result + ".message()};" + NEW_LINE
                + "            }" + NEW_LINE
                + "        }" + NEW_LINE
                + "    }" + NEW_LINE
                + "    check " + result + ";" + NEW_LINE
                + "    return http:OK;" + NEW_LINE
                + "}";
    }

    private static String listEndpoint(String agent, Kind kind, String name, String path) {
        String select = kind.listSelect().formatted(name).replace(NEW_LINE, NEW_LINE + "        ");
        return "resource function get " + path + "() returns string[]|http:NotFound|error {" + NEW_LINE
                + "    if " + agent + ".getStatus(instanceId) is workflow:InstanceNotFoundError {" + NEW_LINE
                + "        return http:NOT_FOUND;" + NEW_LINE
                + "    }" + NEW_LINE
                + "    " + kind.listType() + "[] pending = check " + kind.list() + "(instanceId);" + NEW_LINE
                + "    return from " + kind.listType() + " item in pending" + NEW_LINE
                + "        " + select + ";" + NEW_LINE
                + "}";
    }

    // The path parameter that names the task: the default name if present, else the path's first parameter.
    private static String taskIdVariable(Function shaped, Kind kind) {
        List<HandlerParameter> inPath = shaped == null
                ? List.of(new HandlerParameter("string", kind.defaultIdName(), true))
                : HttpAgentTriggerChannel.pathParameters(shaped);
        return inPath.stream().filter(p -> kind.defaultIdName().equals(p.name())).findFirst()
                .or(() -> inPath.stream().findFirst())
                .map(HandlerParameter::name)
                .orElseThrow(() -> new GenerationRefusedException(AgentTriggerContext.AGENT_TASK_PROPERTY,
                        "Add a path parameter for the " + kind.noun() + " ID to the resource path, such as [string "
                                + kind.defaultIdName() + "]."));
    }

    private static String payloadName(Function shaped) {
        String payload = shaped == null ? DEFAULT_PAYLOAD_NAME : HttpAgentTriggerChannel.payloadName(shaped);
        if (payload == null) {
            throw new GenerationRefusedException(AgentTriggerContext.AGENT_TASK_PROPERTY,
                    "Add a payload that carries the decision.");
        }
        return payload;
    }

    private static String roleHeader(AgentTriggerContext context) {
        String header = context.formValue(CALLER_ROLE_HEADER).strip();
        if (header.length() >= 2 && header.startsWith("\"") && header.endsWith("\"")) {
            header = header.substring(1, header.length() - 1).strip();
        }
        return header.isEmpty() ? DEFAULT_ROLE_HEADER : header;
    }

    private static String nameOf(String agentTask) {
        return agentTask.substring(agentTask.indexOf(':') + 1);
    }
}
