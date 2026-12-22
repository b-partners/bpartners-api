# analysis_project -> monitored_request

Copies the `analysis_project` rows of bpartners-api to the monitored requests of the analysis API.
Nothing is deleted from `analysis_project`.

| analysis_project | monitored_request |
|---|---|
| `analysis_2d_datetime` not null | one `DETECTION_2D`, id `detection_identifier`, else `{id}:detection-2d` |
| `model_3d_datetime` not null | one `MODEL_3D`, id `{id}:model-3d` |
| drafts (both null) | ignored |
| `user.analysis_consumer_id`, else the consumer of the same email | `consumerId` |
| `project_key`, `external_reference`, `address`, `zone` | same |
| datetime of the step, read as UTC | `creationDatetime` |

No consumer is created. A user without `analysis_consumer_id` takes the one of the non admin consumer
having the same email, and is skipped and listed when there is none. A request already monitored with
the same type and project key or external reference is skipped, so the script can run again.

Requires `psql` and Python 3.

```bash
export BPARTNERS_DATABASE_URL=postgresql://user:password@host:5432/bpartners
export ANALYSIS_BASE_URL=https://analysis.example
export ANALYSIS_ADMIN_API_KEY=...
python3 tools/analysis-migration/migrate_monitored_requests.py
python3 tools/analysis-migration/migrate_monitored_requests.py --apply
```

Without `--apply`, nothing is written.
