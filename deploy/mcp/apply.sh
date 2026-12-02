#!/usr/bin/env bash
# WHEN: chạy trước rollout restart của CI, sau các stage build/security/chart.
# WHERE: chỉ Deployment Kho dev hoặc beta đã đối chiếu; dùng kube context của runner.
# WHO: credential riêng môi trường từ CI/Secret/runtime, không lấy token app khác.
set +x
set -euo pipefail

task_environment="${ENV:-}"
task_namespace="${KUBE_NAMESPACE:-}"
task_deployment="${KUBE_DEPLOYMENT:-}"
task_directory="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

if [[ "${ENABLE_KUBE_DEPLOY:-false}" != "true" ]]; then
    echo 'MCP configuration skipped: ENABLE_KUBE_DEPLOY is not true.'
    exit 0
fi

case "$task_environment" in
    dev)
        task_expected_namespace=scm
        task_container=scm-inv-service
        task_token_patch="$task_directory/token-secret.patch.yaml"
        ;;
    beta)
        task_expected_namespace=erp
        task_container=scm-inv-service-v3
        task_token_patch="$task_directory/beta-token-secret.patch.yaml"
        ;;
    *)
        echo 'MCP config refused: only ENV=dev or ENV=beta is supported.' >&2
        exit 1
        ;;
esac

if [[ "$task_namespace" != "$task_expected_namespace" || "$task_deployment" != "$task_container" ]]; then
    echo "MCP config refused: expected namespace=$task_expected_namespace, deployment=$task_container for $task_environment." >&2
    exit 1
fi

# Không đổi current-context: bước restart kế thừa phải dùng cùng đích với patch.
# Kiểm container trước để strategic merge không vô tình thêm một container mới.
task_actual_container="$(kubectl -n "$task_namespace" get deployment "$task_deployment" \
    -o "jsonpath={.spec.template.spec.containers[?(@.name==\"$task_container\")].name}")"
if [[ "$task_actual_container" != "$task_container" ]]; then
    echo 'MCP config refused: the expected inventory container was not found in the runner kube context.' >&2
    exit 1
fi

if [[ "$task_environment" == beta ]]; then
    task_instance="$(kubectl -n "$task_namespace" get deployment "$task_deployment" \
        -o 'jsonpath={.spec.template.metadata.labels.app\.instance}')"
    if [[ "$task_instance" != beta ]]; then
        echo 'MCP config refused: the target pod template must have app.instance=beta.' >&2
        exit 1
    fi
fi

# Gateway/JWKS chưa chạy thì dừng trước khi tạo Secret hoặc thay pod template.
# Kiểm hai workload cố định, không scale hay sửa cấu hình dịch vụ MCP Center.
for task_component in mcp-gateway mcp-orchestrator; do
    task_ready="$(kubectl -n knowledge get deployment "$task_component" \
        -o 'jsonpath={.status.readyReplicas}')"
    if [[ ! "$task_ready" =~ ^[1-9][0-9]*$ ]]; then
        echo "MCP config refused: knowledge/$task_component has no Ready replica." >&2
        exit 1
    fi
done

# Token từ CI truyền qua stdin, không nằm trong argv, file tạm hoặc output.
# GitLab variable phải được scope theo môi trường, không dùng chung token dev/beta.
if [[ -n "${MCPC_REG_TOKEN:-}" ]]; then
    printf '%s' "$MCPC_REG_TOKEN" \
        | kubectl -n "$task_namespace" create secret generic scm-inv-mcp \
            --from-file=MCPC_REG_TOKEN=/dev/stdin --dry-run=client -o yaml \
        | kubectl -n "$task_namespace" apply -f - >/dev/null
fi

# Chỉ đọc marker có key, không lấy base64 của token ra output.
task_secret_present="$(kubectl -n "$task_namespace" get secret scm-inv-mcp \
    --ignore-not-found -o 'go-template={{if .data}}{{if index .data "MCPC_REG_TOKEN"}}present{{end}}{{end}}')"
task_env_patch="$task_directory/$task_environment-env.patch.yaml"

if [[ "$task_secret_present" == present ]]; then
    # Ghép hai patch không chứa secret tại local; chỉ một lần sửa pod template.
    task_merged_patch="$(kubectl patch --local -f "$task_env_patch" --type=strategic \
        --patch-file "$task_token_patch" -o yaml)"
    kubectl -n "$task_namespace" patch deployment "$task_deployment" --type=strategic \
        --patch "$task_merged_patch" >/dev/null
else
    # Giữ token env/valueFrom đã được cấp trực tiếp cho chính workload này.
    task_existing_token="$(kubectl -n "$task_namespace" get deployment "$task_deployment" \
        -o "jsonpath={.spec.template.spec.containers[?(@.name==\"$task_container\")].env[?(@.name==\"MCPC_REG_TOKEN\")].value}")"
    task_existing_reference="$(kubectl -n "$task_namespace" get deployment "$task_deployment" \
        -o "jsonpath={.spec.template.spec.containers[?(@.name==\"$task_container\")].env[?(@.name==\"MCPC_REG_TOKEN\")].valueFrom}")"
    if [[ -z "$task_existing_token" && -z "$task_existing_reference" ]]; then
        echo "MCP config refused: provision a $task_environment MCPC_REG_TOKEN in CI, Secret scm-inv-mcp or Deployment first." >&2
        exit 1
    fi
    unset task_existing_token task_existing_reference
    kubectl -n "$task_namespace" patch deployment "$task_deployment" --type=strategic \
        --patch-file "$task_env_patch" >/dev/null
fi

echo "MCP $task_environment configuration applied; the existing CI job continues its rollout restart."
