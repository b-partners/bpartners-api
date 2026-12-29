#!/usr/bin/env bash
# Lets GitHub Actions deploy by itself. Run by an administrator, once per environment. Can be run again safely.
# Usage: .scripts/bootstrap.sh <aws-account-id> <env>...
set -euo pipefail

if [ $# -lt 2 ]; then
  echo "Usage: $0 <aws-account-id> <env>..." >&2
  exit 1
fi

ACCOUNT=$1
shift
export AWS_REGION=eu-west-3
TEMPLATE="$(dirname "$0")/../cf-stacks/github-bootstrap-stack.yml"
OIDC_HOST=token.actions.githubusercontent.com

for env in "$@"; do
  if [ "$env" != preprod ] && [ "$env" != prod ]; then
    echo "Unknown environment: $env" >&2
    exit 1
  fi
done

current=$(aws sts get-caller-identity --query Account --output text)
if [ "$current" != "$ACCOUNT" ]; then
  echo "Connected to the account $current instead of $ACCOUNT: check AWS_PROFILE" >&2
  exit 1
fi

# An account holds a single GitHub provider, shared with the other repositories
providers=$(aws iam list-open-id-connect-providers --query 'OpenIDConnectProviderList[].Arn' --output text)
if [[ "$providers" != *"$OIDC_HOST"* ]]; then
  aws iam create-open-id-connect-provider --url "https://$OIDC_HOST" --client-id-list sts.amazonaws.com
fi

for env in "$@"; do
  aws cloudformation deploy --stack-name "$env-github-bootstrap-bpartners" --template-file "$TEMPLATE" \
    --capabilities CAPABILITY_NAMED_IAM --no-fail-on-empty-changeset --parameter-overrides "Env=$env"

  # The CI only edits roles that already carry their ceiling: put it on those created before the bootstrap
  roles=$(aws iam list-roles --query "Roles[?starts_with(RoleName, 'bpartners-$env-')].RoleName" --output text)
  for role in $roles; do
    case "$role" in
      "bpartners-$env-ExecutionRole" | "bpartners-$env-ScheduledEventExecutionRole") ceiling=runtime-ceiling ;;
      "bpartners-$env-github-deploy" | "bpartners-$env-github-ops" | "bpartners-$env-github-publish" | \
        "bpartners-$env-cloudformation") ceiling=deploy-ceiling ;;
      *) continue ;;
    esac
    aws iam put-role-permissions-boundary --role-name "$role" \
      --permissions-boundary "arn:aws:iam::$ACCOUNT:policy/bpartners-$env-$ceiling"
    echo "$role is now under $ceiling"
  done
done
