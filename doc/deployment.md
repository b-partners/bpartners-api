# Deployment and AWS permissions

GitHub Actions holds no AWS key. Each job gets temporary credentials through OIDC, for one role:

| Role | Used by | Can |
|---|---|---|
| `bpartners-<env>-github-deploy` | `cd-*` | update the stacks of `<env>` through the CloudFormation role |
| `bpartners-<env>-github-ops` | health checks, version cleaning | read the API url, delete old Lambda versions |
| `bpartners-<env>-github-publish` | `publish-client` | publish to CodeArtifact |
| `bpartners-<env>-cloudformation` | CloudFormation only | manage the resources of `<env>` |

These roles only trust the branch named after `<env>`. **Both branches must be protected.**

The roles of the Lambdas and of the scheduler carry the `bpartners-<env>-runtime-boundary` boundary.
When the code calls a new AWS action, add it to `compute-permission-stack.yml` **and** to the boundary in
`github-deploy-stack.yml`, then have an administrator redeploy the latter.

## First installation

Run by an administrator, for `preprod` first, then for `prod` once preprod is validated.

```bash
ENV=preprod
export AWS_REGION=eu-west-3

# 1. OIDC, roles and artifact bucket. An account accepts a single GitHub provider:
#    use CreateOidcProvider=false if this command lists token.actions.githubusercontent.com
aws iam list-open-id-connect-providers
aws cloudformation deploy --stack-name $ENV-github-bpartners \
  --template-file cf-stacks/github-deploy-stack.yml --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides Env=$ENV CreateOidcProvider=true

# 2. Replace AdministratorAccess. The CI cannot do it: it only edits roles that already have the boundary
for s in permission:compute-permission scheduler:scheduler; do
  aws cloudformation deploy --stack-name $ENV-${s%%:*}-bpartners \
    --template-file cf-stacks/${s##*:}-stack.yml --capabilities CAPABILITY_NAMED_IAM \
    --parameter-overrides Env=$ENV
done
```

3. In GitHub, **Settings > Secrets and variables > Actions > Variables**, create
   `PREPROD_AWS_ACCOUNT_ID` and `PROD_AWS_ACCOUNT_ID` (same value if the account is shared).
4. Push the branch of the environment, check the `CD *` and `Health check infra` workflows, then test file
   upload, emails, user creation and push notifications.
5. Once both environments work, delete the `*_AWS_ACCESS_KEY_ID` and `*_AWS_SECRET_ACCESS_KEY` secrets
   and the matching IAM keys. Keep `POJA_GH_TOKEN_FOR_CONVENTIONAL_CHANGELOG`, used by the releases, and the
   other `POJA_*` secrets if `health-check-poja` is to be restored.

## Storage

The files are in the bucket created by the `<env>-storage-bpartners` stack, whose name is in
`/bpartners/<env>/s3/bucket-name`. The CI has no permission to create or change a bucket: there is one bucket
per environment. Never deploy `storage-bucket-stack.yml` as `<env>-bucket-bpartners`, it would create a second one.

The database is hosted by Neon. Do not update the `<env>-storage-bpartners` stack: it still declares the former
RDS database, and would point `/bpartners/<env>/db/url` back to it.

## Network

The VPC and its security group (`/bpartners/sg/id`) are not managed by a stack. Never deploy
`network-stack.yml` or run `cd-network.yml` in the current account: it would create a second VPC.

An administrator closes SSH and PostgreSQL to the internet on the existing group:

```bash
SG=$(aws ssm get-parameter --name /bpartners/sg/id --query Parameter.Value --output text)
for port in 22 5432; do
  aws ec2 revoke-security-group-ingress --group-id $SG --protocol tcp --port $port --cidr 0.0.0.0/0
done
```

This group allows all the traffic between its members: never attach it to GeoServer or to any other exposed
machine.
