# Deployment and AWS permissions

GitHub Actions holds no AWS key. Each job gets temporary credentials through OIDC, for one role:

| Role | Used by | Can |
|---|---|---|
| `bpartners-<env>-github-roles` | `cd-github-roles` | create and update the four roles below |
| `bpartners-<env>-github-deploy` | the other `cd-*` | update the stacks of `<env>` through the CloudFormation role |
| `bpartners-<env>-github-ops` | health checks, version cleaning | read the API url, delete old Lambda versions |
| `bpartners-<env>-github-publish` | `publish-client` | publish to CodeArtifact |
| `bpartners-<env>-cloudformation` | CloudFormation only | manage the resources of `<env>` |

These roles only trust the branch named after `<env>`. **Both branches must be protected.**

## Automatic deployment

A push on `preprod` or `prod` runs `cd.yml`, which deploys the environment named after the branch, in this order:
roles of the CI, events, permissions of the Lambdas, then schedulers and api. A step that fails stops the ones that
depend on it.

The CI creates its own roles, so two ceilings keep a push from giving itself more:

| Ceiling | Limits |
|---|---|
| `bpartners-<env>-deploy-ceiling` | the roles of `github-deploy-stack.yml` |
| `bpartners-<env>-runtime-ceiling` | the roles of the Lambdas and of the scheduler |

They are in `github-bootstrap-stack.yml`, which the CI cannot change. When the code calls a new AWS action, add it to
`compute-permission-stack.yml`. If the ceiling does not allow it yet, add it there too and run the bootstrap again.

## Bootstrap

AWS has to trust GitHub a first time. An administrator runs this once per environment, right before the first push:

```bash
AWS_PROFILE=<admin profile> .scripts/bootstrap.sh <aws-account-id> preprod prod
```

The script can be run again safely. In GitHub, **Settings > Secrets and variables > Actions > Variables**,
`PREPROD_AWS_ACCOUNT_ID` and `PROD_AWS_ACCOUNT_ID` must hold the account of each environment.

To install a new account, the SSM parameters `/bpartners/<env>/*`, the network and the file bucket must exist first:
the CI does not create them.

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
