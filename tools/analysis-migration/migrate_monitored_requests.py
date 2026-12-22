#!/usr/bin/env python3
import argparse
import csv
import io
import json
import os
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

PAGE_SIZE = 500

PROJECTS_QUERY = """
select p.id,
       p.user_id,
       p.project_key,
       p.external_reference,
       p.detection_identifier,
       p.address,
       p.zone,
       to_char(p.analysis_2d_datetime, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') as analysis_2d_datetime,
       to_char(p.model_3d_datetime, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') as model_3d_datetime,
       u.analysis_consumer_id,
       nullif(trim(concat_ws(' ', u.first_name, u.last_name)), '') as user_name,
       u.email
from analysis_project p
         join "user" u on u.id = p.user_id
where p.analysis_2d_datetime is not null
   or p.model_3d_datetime is not null
order by p.user_id, p.creation_datetime, p.id
"""


def psql(database_url, sql):
    return subprocess.run(
        ["psql", database_url, "-X", "-q", "--csv", "-v", "ON_ERROR_STOP=1", "-c", sql],
        check=True,
        capture_output=True,
        text=True,
    ).stdout


def read_projects(database_url):
    return list(csv.DictReader(io.StringIO(psql(database_url, PROJECTS_QUERY))))


def literal(value):
    return "'" + value.replace("'", "''") + "'"


def assign_consumer_id(database_url, user_id, consumer_id):
    sql = (
        'update "user" set analysis_consumer_id = coalesce(analysis_consumer_id, '
        + literal(consumer_id)
        + ") where id = "
        + literal(user_id)
        + " returning analysis_consumer_id"
    )
    return next(csv.DictReader(io.StringIO(psql(database_url, sql))))["analysis_consumer_id"]


class AnalysisApi:
    def __init__(self, base_url, api_key):
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key

    def call(self, method, path, body=None):
        request = urllib.request.Request(
            self.base_url + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={"x-api-key": self.api_key, "Content-Type": "application/json"},
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            return json.loads(response.read() or "null")

    def consumer_exists(self, consumer_id):
        try:
            self.call("GET", "/v1/consumers/" + urllib.parse.quote(consumer_id, safe=""))
            return True
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return False
            raise

    def consumer_id_of(self, email):
        if not email:
            return None
        query = urllib.parse.urlencode({"email": email})
        ids = [
            consumer["id"]
            for consumer in self.call("GET", "/v1/consumers?" + query)
            if (consumer.get("email") or "").lower() == email.strip().lower()
            and consumer.get("role") != "ADMIN"
        ]
        if len(ids) > 1:
            raise ValueError("several consumers share the email of this user: " + ", ".join(ids))
        return ids[0] if ids else None

    def monitored_requests(self, consumer_id):
        page = 1
        while True:
            query = urllib.parse.urlencode(
                {"consumerId": consumer_id, "page": page, "pageSize": PAGE_SIZE}
            )
            requests = self.call("GET", "/v1/monitored-requests?" + query)
            yield from requests
            if len(requests) < PAGE_SIZE:
                return
            page += 1

    def record(self, request_id, body):
        self.call("PUT", "/v1/monitored-requests/" + urllib.parse.quote(request_id, safe=""), body)


def requests_of(project):
    steps = (
        ("DETECTION_2D", "analysis_2d_datetime", ":detection-2d", project["detection_identifier"]),
        ("MODEL_3D", "model_3d_datetime", ":model-3d", ""),
    )
    for request_type, datetime_column, suffix, preferred_id in steps:
        if not project[datetime_column]:
            continue
        body = {
            "type": request_type,
            "projectKey": project["project_key"],
            "externalReference": project["external_reference"] or None,
            "address": project["address"] or None,
            "zone": project["zone"] or None,
            "creationDatetime": project[datetime_column],
        }
        usable = preferred_id and "/" not in preferred_id
        yield preferred_id if usable else project["id"] + suffix, project["id"] + suffix, body


def migrate(database_url, api, projects, apply):
    by_user = {}
    for project in projects:
        by_user.setdefault(project["user_id"], []).append(project)

    counts = {"aligned": 0, "without_consumer": 0, "recorded": 0, "already_there": 0, "failed": 0}
    for user_id, user_projects in by_user.items():
        try:
            migrate_user(database_url, api, user_id, user_projects, apply, counts)
        except (urllib.error.URLError, subprocess.CalledProcessError, ValueError) as error:
            counts["failed"] += 1
            print("User " + user_id + " failed: " + describe(error), file=sys.stderr)
    return counts


def migrate_user(database_url, api, user_id, projects, apply, counts):
    user = projects[0]
    consumer_id = user["analysis_consumer_id"]
    if consumer_id and not api.consumer_exists(consumer_id):
        consumer_id = None
    elif not consumer_id:
        consumer_id = api.consumer_id_of(user["email"])
        if consumer_id:
            counts["aligned"] += 1
            if apply:
                assign_consumer_id(database_url, user_id, consumer_id)
    if not consumer_id:
        counts["without_consumer"] += 1
        print("User " + user_id + " has no consumer in the analysis api", file=sys.stderr)
        return

    existing = list(api.monitored_requests(consumer_id))
    ids = {request["id"] for request in existing}
    keys = {(request["type"], request["projectKey"]) for request in existing}
    references = {
        (request["type"], request["externalReference"])
        for request in existing
        if request.get("externalReference")
    }

    for project in projects:
        for request_id, fallback_id, body in requests_of(project):
            if (
                fallback_id in ids
                or (body["type"], body["projectKey"]) in keys
                or (body["type"], body["externalReference"]) in references
            ):
                counts["already_there"] += 1
                continue
            if request_id in ids:
                request_id = fallback_id
            ids.add(request_id)
            if apply:
                api.record(request_id, {**body, "consumerId": consumer_id})
            counts["recorded"] += 1


def describe(error):
    if isinstance(error, urllib.error.HTTPError):
        return str(error.code) + " " + error.url + " " + error.read().decode(errors="replace")
    if isinstance(error, subprocess.CalledProcessError):
        return error.stderr
    return str(error)


def main():
    parser = argparse.ArgumentParser(
        description="Copy analysis_project rows to the monitored requests of the analysis API."
    )
    parser.add_argument("--apply", action="store_true", help="write, instead of only counting")
    arguments = parser.parse_args()

    database_url = os.environ["BPARTNERS_DATABASE_URL"]
    api = AnalysisApi(os.environ["ANALYSIS_BASE_URL"], os.environ["ANALYSIS_ADMIN_API_KEY"])
    projects = read_projects(database_url)
    counts = migrate(database_url, api, projects, arguments.apply)

    mode = "applied" if arguments.apply else "dry run"
    print(mode + ": " + str(len(projects)) + " projects, " + json.dumps(counts))
    sys.exit(1 if counts["failed"] else 0)


if __name__ == "__main__":
    main()
