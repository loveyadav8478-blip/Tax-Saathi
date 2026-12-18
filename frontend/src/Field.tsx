import type { Correction, Issue } from "./api";
import { STATES } from "./states";
import { longDate, problemWith, type FieldSpec } from "./values";

interface Props {
  path: string;
  field: FieldSpec;
  value: string;
  issues: Issue[];
  correction: Correction | undefined;
  disabled: boolean;
  onChange: (value: string) => void;
}

/** One value on the invoice, marked when something is wrong with it. */
export function Field({ path, field, value, issues, correction, disabled, onChange }: Props) {
  const typingProblem = problemWith(field, value);
  const hasError = typingProblem !== null || issues.some((issue) => issue.severity === "ERROR");
  const mark = hasError ? "error" : issues.length > 0 ? "note" : "";
  const help = typingProblem
    ?? (correction ? (correction.aiValue ? `Was read as ${correction.aiValue}` : "Added by you") : null)
    ?? (field.kind === "date" ? longDate(value) : null);
  const common = {
    id: path,
    value,
    disabled,
    "aria-invalid": hasError || undefined,
    "aria-describedby": help ? path + "-help" : undefined,
  };
  return (
    <label className={`field field-${field.kind} ${mark}`}>
      <span className="label">{field.label}</span>
      {field.kind === "state" ? (
        <select {...common} onChange={(event) => onChange(event.target.value)}>
          <option value="">Not printed</option>
          {STATES.map(([code, name]) => (
            <option key={code} value={code}>{code} {name}</option>
          ))}
        </select>
      ) : (
        <input
          {...common}
          type="text"
          inputMode={field.kind === "number" ? "decimal" : undefined}
          autoComplete="off"
          spellCheck={false}
          title={value}
          onChange={(event) => onChange(event.target.value)}
        />
      )}
      {help && <span className="help" id={path + "-help"}>{help}</span>}
    </label>
  );
}
