#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -f scripts/env.sh ]; then
 set +u
 source scripts/env.sh
 set -u
fi
FINANCE_CP='build:libs/gaussdbjdbc.jar'
FINANCE_ACTION="${1:-launch}"
case "$FINANCE_ACTION" in
  acceptance) exec java -cp "$FINANCE_CP" expt.db.finance.Acceptance config/db.properties init ;;
  advanced) exec java -cp "$FINANCE_CP" expt.db.finance.Acceptance config/db.properties advanced ;;
  resume-reports) exec java -cp "$FINANCE_CP" expt.db.finance.Acceptance config/db.properties resume-reports ;;
  verify) exec java -cp "$FINANCE_CP" expt.db.finance.Acceptance config/db.properties verify ;;
  launch) exec java -cp "$FINANCE_CP" expt.db.finance.launch config/db.properties ;;
  reports) shift || true; exec java -cp "$FINANCE_CP" expt.db.finance.Reports config/db.properties ${1:+"$@"} ;;
  reconcile) exec java -cp "$FINANCE_CP" expt.db.finance.Reconcile config/db.properties ;;
  benchmark) exec java -cp "$FINANCE_CP" expt.db.finance.Benchmark config/db.properties ;;
  api) exec java -cp "$FINANCE_CP" expt.db.finance.ApiServer config/db.properties "${2:-8080}" ;;
  provision) exec java -cp "$FINANCE_CP" expt.db.finance.Provision "${2:?database private IP required}" ;;
  permissions) exec java -cp "$FINANCE_CP" expt.db.finance.PermissionCheck "${2:?database private IP required}" ;;
  roles) exec java -cp "$FINANCE_CP" expt.db.finance.RoleCheck "${2:?database private IP required}" ;;
  *) echo 'Actions: provision IP | acceptance | advanced | resume-reports | verify | launch | reports [start end] | reconcile | benchmark | api [port] | permissions IP | roles IP'; exit 2 ;;
esac
