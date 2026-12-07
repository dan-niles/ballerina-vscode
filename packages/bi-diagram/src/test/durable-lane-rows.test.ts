/**
 * Copyright (c) 2026, WSO2 LLC. (https://www.wso2.com) All Rights Reserved.
 *
 * WSO2 LLC. licenses this file to you under the Apache License,
 * Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import { AgentUsage } from "@wso2/ballerina-core";

import { durableHasSenders, durableLaneKeys, durableLeftSenders, humanTaskLane } from "../components/nodes/AgentWidget/agentNodeLayout";

const usage = (label: string, channel?: string): AgentUsage => ({
    label,
    channel,
    documentUri: "main.bal",
    position: { startLine: 1, startColumn: 0, endLine: 1, endColumn: 0 },
});

describe("durable agent lane rows", () => {
    const humanTasks = [{ name: "managerApproval" }];
    const events = [{ name: "bill" }];

    it("keys a human task lane apart from an event of the same name", () => {
        expect(humanTaskLane("managerApproval")).toBe("humanTask:managerApproval");
        expect(durableLaneKeys(humanTasks, events)).toEqual(["humanTask:managerApproval", "bill"]);
    });

    it("gives a human task its completers and an Add Trigger row, like an event", () => {
        const usages = [usage("POST /tasks/[string taskId]/complete", "humanTask:managerApproval"), usage("POST /bill", "bill")];
        expect(durableLeftSenders(humanTasks, events, usages, true, true)).toEqual([2, 2]);
        expect(durableLeftSenders(humanTasks, events, [], true, false)).toEqual([0, 1]);
    });

    it("widens the column when only a human task has completers", () => {
        const lanes = durableLaneKeys(humanTasks, events);
        expect(durableHasSenders(lanes, [usage("POST /tasks/[string taskId]/complete", "humanTask:managerApproval")])).toBe(true);
        expect(durableHasSenders(lanes, [usage("POST /")])).toBe(false);
    });
});
