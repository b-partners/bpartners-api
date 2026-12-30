#!/bin/bash
# Creates or updates the IAM roles of bpartners-api. Run once per environment by an AWS admin,
# then only when the permissions change. See doc/deployment.md
set -euo pipefail

export AWS_REGION=eu-west-3
OIDC_HOST=token.actions.githubusercontent.com
STACKS_DIR="$(cd "$(dirname "$0")/../cf-stacks" && pwd)"

usage() {
  cat >&2 <<USAGE
Usage: [AWS_PROFILE=admin] $0 <command> <preprod|prod>
  ci       create or update the roles of the CI (changes nothing for the running app)
  runtime  create or update the roles of the lambdas and of the schedules, without admin rights
  cleanup  delete the former role of the schedules, once the scheduler stack no longer uses it
USAGE
  exit 1
}

[ $# -eq 2 ] || usage
COMMAND=$1
ENV=$2
case "$COMMAND" in ci | runtime | cleanup) ;; *) usage ;; esac
case "$ENV" in preprod | prod) ;; *) usage ;; esac

deploy_stack() { # name, template, options...
  local name=$1 template=$2
  shift 2
  aws cloudformation deploy --stack-name "$name" --template-file "$STACKS_DIR/$template" \
    --capabilities CAPABILITY_NAMED_IAM --no-fail-on-empty-changeset \
    --tags app=bpartners "env=$ENV" user:poja=bpartners --parameter-overrides "Env=$ENV" "$@"
}

create_oidc_provider() {
  local providers
  providers=$(aws iam list-open-id-connect-providers --query 'OpenIDConnectProviderList[].Arn' --output text)
  if grep -qF "$OIDC_HOST" <<<"$providers"; then
    echo "GitHub OIDC provider already exists."
    return
  fi
  aws iam create-open-id-connect-provider --url "https://$OIDC_HOST" --client-id-list sts.amazonaws.com >/dev/null
  echo "GitHub OIDC provider created."
}

delete_former_scheduler_role() {
  local role="bpartners-$ENV-ScheduledEventExecutionRole" roles schedules group schedule used items item
  roles=$(aws iam list-roles --query "Roles[?RoleName=='$role'].RoleName" --output text)
  if [ -z "$roles" ]; then
    echo "$role is already deleted."
    return
  fi
  schedules=$(aws scheduler list-schedules --query 'Schedules[].[GroupName,Name]' --output text)
  while read -r group schedule; do
    [ -n "$schedule" ] || continue
    used=$(aws scheduler get-schedule --group-name "$group" --name "$schedule" --query Target.RoleArn --output text)
    if [ "${used##*/}" = "$role" ]; then
      echo "$schedule still uses $role: deploy the scheduler stack first." >&2
      exit 1
    fi
  done <<<"$schedules"
  # Admin rights first, so that the role never gets them back while its deny is removed
  items=$(aws iam list-attached-role-policies --role-name "$role" --query 'AttachedPolicies[].PolicyArn' --output text)
  for item in $items; do aws iam detach-role-policy --role-name "$role" --policy-arn "$item"; done
  items=$(aws iam list-role-policies --role-name "$role" --query PolicyNames --output text)
  for item in $items; do aws iam delete-role-policy --role-name "$role" --policy-name "$item"; done
  aws iam delete-role --role-name "$role"
  echo "Done. $role is deleted."
}

ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
echo "Account: $ACCOUNT_ID ($(aws sts get-caller-identity --query Arn --output text))"
read -r -p "Run '$COMMAND' for '$ENV' on this account? [y/N] " answer
[ "$answer" = y ] || { echo "Aborted."; exit 1; }

case "$COMMAND" in
ci)
  create_oidc_provider
  deploy_stack "$ENV-github-bpartners" github-deploy-stack.yml
  echo "Done. The GitHub Actions variable ${ENV^^}_AWS_ACCOUNT_ID must be $ACCOUNT_ID"
  ;;
runtime)
  deploy_stack "$ENV-permission-bpartners" compute-permission-stack.yml \
    --role-arn "arn:aws:iam::$ACCOUNT_ID:role/bpartners-$ENV-cloudformation-iam"
  echo "Done. The lambdas and the schedules have their own roles, without admin rights."
  ;;
cleanup) delete_former_scheduler_role ;;
esac
