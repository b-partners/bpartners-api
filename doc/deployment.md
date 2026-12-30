# Deployment and AWS permissions

GitHub Actions holds no AWS key. Each job gets temporary credentials through OIDC, for one role:

| Role | Used by | Can |
|---|---|---|
| `bpartners-<env>-github-deploy` | `cd-*` | update the stacks of `<env>` through the CloudFormation role |
| `bpartners-<env>-github-ops` | health checks, version cleaning | read the API url, delete old Lambda versions |
| `bpartners-<env>-github-publish` | `publish-client` | publish to CodeArtifact |
| `bpartners-<env>-cloudformation` | CloudFormation, on behalf of the CI | manage the resources of `<env>`, but no IAM role |
| `bpartners-<env>-cloudformation-iam` | CloudFormation, on behalf of an administrator | manage the two roles of the application below |
| `bpartners-<env>-ExecutionRole` | the Lambdas | what the code calls |
| `bpartners-<env>-SchedulerRole` | the schedules | send events to the bus of `<env>` |

The GitHub roles only trust the branch named after `<env>`. **Both branches must be protected.**

The CI never creates nor changes a role. An administrator does it with `.shell/bootstrap-iam.sh`, once per environment,
then only when the permissions change. When the code calls a new AWS action, add it to `compute-permission-stack.yml`
**and** to the boundary in `github-deploy-stack.yml`, then run `ci` and `runtime` again before merging.

## First installation

For `preprod` first, then for `prod` once preprod is validated. In GitHub, **Settings > Secrets and variables >
Actions > Variables**, `PREPROD_AWS_ACCOUNT_ID` and `PROD_AWS_ACCOUNT_ID` must exist.

```bash
export AWS_PROFILE=bp
.shell/bootstrap-iam.sh ci preprod       # before the merge: roles of the CI
.shell/bootstrap-iam.sh runtime preprod  # before the merge: roles of the Lambdas and of the schedules
.shell/bootstrap-iam.sh cleanup preprod  # after a successful CD scheduler: deletes the former role of the schedules
```

The first deployment of the scheduler stack shows a `DELETE_FAILED` on `ScheduledEventExecutionRole`: this is expected,
the CI has no right on IAM. The stack still ends as `UPDATE_COMPLETE`, and `cleanup` deletes the role.

Once both environments work, delete the `*_AWS_ACCESS_KEY_ID` and `*_AWS_SECRET_ACCESS_KEY` secrets and the matching
IAM keys. Keep `POJA_GH_TOKEN_FOR_CONVENTIONAL_CHANGELOG`, used by the releases, and the other `POJA_*` secrets if
`health-check-poja` is to be restored.

## Storage

The files are in the bucket created by the `<env>-storage-bpartners` stack, whose name is in
`/bpartners/<env>/s3/bucket-name`. The CI has no permission to create or change a bucket: there is one bucket
per environment. Never deploy `storage-bucket-stack.yml` as `<env>-bucket-bpartners`, it would create a second one.

The database is hosted by Neon. Do not update the `<env>-storage-bpartners` stack: it still declares the former
RDS database, and would point `/bpartners/<env>/db/url` back to it.

## Network

The VPC and its security group (`/bpartners/sg/id`) are not managed by a stack. Never deploy
`network-stack.yml` in the current account: it would create a second VPC.

An administrator closes SSH and PostgreSQL to the internet on the existing group:

```bash
SG=$(aws ssm get-parameter --name /bpartners/sg/id --query Parameter.Value --output text)
for port in 22 5432; do
  aws ec2 revoke-security-group-ingress --group-id $SG --protocol tcp --port $port --cidr 0.0.0.0/0
done
```

This group allows all the traffic between its members: never attach it to GeoServer or to any other exposed
machine.
