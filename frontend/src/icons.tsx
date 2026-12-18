/** Drawn here, so nothing is loaded from elsewhere. Decorative: the text beside an icon says the same. */
const PATHS = {
  upload: "M12 16V4m0 0L7 9m5-5 5 5M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3",
  export: "M12 4v12m0 0 5-5m-5 5-5-5M4 20h16",
  plus: "M12 5v14M5 12h14",
  search: "M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14Zm5-2 4 4",
  more: "M5 12h.01M12 12h.01M19 12h.01",
  back: "M19 12H5m0 0 6-6m-6 6 6 6",
  forward: "M5 12h14m0 0-6-6m6 6-6 6",
  check: "m5 12.5 4.5 4.5L19 7.5",
  remove: "M6 6l12 12M18 6 6 18",
} as const;

export function Icon({ name }: { name: keyof typeof PATHS }) {
  return (
    <svg className={"icon icon-" + name} viewBox="0 0 24 24" aria-hidden="true">
      <path d={PATHS[name]} />
    </svg>
  );
}
