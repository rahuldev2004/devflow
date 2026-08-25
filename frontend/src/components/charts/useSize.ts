import { useLayoutEffect, useRef, useState } from 'react';
import type { RefObject } from 'react';

/**
 * The width of an element, tracked.
 *
 * Charts here draw at real pixel coordinates rather than through a `viewBox`, which
 * means they need a number before they can draw. The alternative - one nominal
 * viewBox scaled by `preserveAspectRatio` - stretches every stroke and circle with
 * the container, so a "2px" line is 2px at one breakpoint and 3.4px at another, and
 * the mark specs stop being specs.
 *
 * `useLayoutEffect` on purpose: it reads `offsetWidth` after the DOM exists and
 * before the browser paints, so the first frame the user sees is already the right
 * size. In an effect it would paint an empty box first and then jump.
 */
export function useSize<T extends HTMLElement = HTMLDivElement>(): [RefObject<T | null>, number] {
  const ref = useRef<T | null>(null);
  const [width, setWidth] = useState(0);

  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) {
      return;
    }

    // Round down: a fractional container width plus an integer margin is how a chart
    // ends up one subpixel wider than its card and triggers a horizontal scrollbar.
    const measure = () => setWidth(Math.floor(element.getBoundingClientRect().width));
    measure();

    if (typeof ResizeObserver === 'undefined') {
      // Older Safari, and jsdom. A window listener catches the common case - the
      // browser being resized - and misses only a sibling growing beside us.
      window.addEventListener('resize', measure);
      return () => window.removeEventListener('resize', measure);
    }

    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  return [ref, width];
}
