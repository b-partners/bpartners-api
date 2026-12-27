# Deployment and AWS permissions

GitHub Actions holds no AWS key. Each job gets temporary credentials through OIDC, for one role:

| Role | Used by | Can |
|---|---|---|
| `bpartners-<env>-github-deploy` | `cd-*` | update the stacks of `<env>` through the CloudFormation role |
| `bpartners-<env>-github-ops` | health checks, version cleaning | read the API url, delete old Lambda versions |
| `bpartners-<env>-github-snapshot` | scheduled snapshot | create and rotate the `<env>-snapshot-*` snapshots |
| `bpartners-<env>-github-publish` | `publish-client` | publish to CodeArtifact |
| `bpartners-<env>-cloudformation` | CloudFormation only | manage the resources of `<env>` |

These roles only trust the branch named after `<env>`, except the snapshot role, which also trusts
`preprod`: GitHub runs scheduled workflows from the default branch. **Both branches must be protected.**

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

In a new account, the network, event, bucket and database stacks and the `/bpartners/*` SSM parameters must
exist before step 2.

## Network

The network is shared and has no CI role: an administrator deploys it. `cd-network.yml` stops working when
the keys are deleted. Review the change set before executing it:

```bash
aws cloudformation deploy --stack-name network-bpartners --template-file cf-stacks/network-stack.yml \
  --no-execute-changeset
```

SSH and PostgreSQL are no longer open to `0.0.0.0/0`. The Lambdas still reach the database because they share
its security group. Never attach that group to GeoServer or to any other exposed machine.
