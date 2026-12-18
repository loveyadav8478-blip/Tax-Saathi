import { useEffect, useRef, useState } from "react";
import { Icon } from "./icons";

export interface Action {
  label: string;
  run: () => void;
}

/** Actions that are needed now and then, so they do not fill every row. */
export function RowMenu({ label, actions }: { label: string; actions: Action[] }) {
  const [place, setPlace] = useState<{ top: number; right: number } | null>(null);
  const button = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const isOpen = place !== null;

  function close(returnFocus: boolean) {
    setPlace(null);
    if (returnFocus) {
      button.current?.focus();
    }
  }

  useEffect(() => {
    if (!isOpen) {
      return;
    }
    menu.current?.querySelector("button")?.focus();
    const onPointerDown = (event: PointerEvent) => {
      if (!menu.current?.contains(event.target as Node) && !button.current?.contains(event.target as Node)) {
        setPlace(null);
      }
    };
    const onScroll = () => setPlace(null);
    document.addEventListener("pointerdown", onPointerDown);
    window.addEventListener("scroll", onScroll, true);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      window.removeEventListener("scroll", onScroll, true);
    };
  }, [isOpen]);

  function moveFocus(step: number) {
    const items = [...menu.current!.querySelectorAll("button")];
    const position = items.indexOf(document.activeElement as HTMLButtonElement);
    items[(position + step + items.length) % items.length]?.focus();
  }

  return (
    <>
      <button
        ref={button}
        type="button"
        className="icon-button"
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={isOpen}
        onClick={() => {
          const box = button.current!.getBoundingClientRect();
          setPlace(isOpen ? null : { top: box.bottom + 4, right: window.innerWidth - box.right });
        }}
      >
        <Icon name="more" />
      </button>
      {place && (
        <div
          ref={menu}
          className="menu"
          role="menu"
          style={place}
          onKeyDown={(event) => {
            if (event.key === "Escape" || event.key === "Tab") {
              close(event.key === "Escape");
            } else if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              moveFocus(event.key === "ArrowDown" ? 1 : -1);
            }
          }}
        >
          {actions.map((action) => (
            <button key={action.label} type="button" role="menuitem" onClick={() => { close(true); action.run(); }}>
              {action.label}
            </button>
          ))}
        </div>
      )}
    </>
  );
}
