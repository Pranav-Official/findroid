import { useLayoutEffect, useRef } from 'react';

export function FittedTitle({
  text,
  as: Tag = 'h1',
  lines = 2,
}: {
  text: string;
  as?: 'h1' | 'strong';
  lines?: number;
}) {
  const ref = useRef<HTMLHeadingElement & HTMLElement>(null);
  useLayoutEffect(() => {
    const title = ref.current!;
    let lastWidth = -1;
    let active = true;

    function fit() {
      if (!title.clientWidth) return;
      lastWidth = title.clientWidth;
      title.style.removeProperty('font-size');
      const largest = parseFloat(getComputedStyle(title).fontSize);
      const minimum = Math.ceil(largest * 0.5);

      function fits() {
        const line = parseFloat(getComputedStyle(title).lineHeight);
        return title.scrollHeight <= lines * line + 1;
      }

      if (fits()) return;
      let low = minimum;
      let high = Math.floor(largest);
      let best = minimum;
      while (low <= high) {
        const size = Math.floor((low + high) / 2);
        title.style.fontSize = size + 'px';
        if (fits()) {
          best = size;
          low = size + 1;
        } else {
          high = size - 1;
        }
      }
      title.style.fontSize = best + 'px';
    }

    fit();
    const observer = new ResizeObserver(() => {
      if (title.clientWidth !== lastWidth) fit();
    });
    observer.observe(title);
    window.addEventListener('resize', fit);
    void document.fonts.ready.then(() => {
      if (active) fit();
    });
    return () => {
      active = false;
      observer.disconnect();
      window.removeEventListener('resize', fit);
    };
  }, [text, lines, Tag]);

  return <Tag ref={ref}>{text}</Tag>;
}
