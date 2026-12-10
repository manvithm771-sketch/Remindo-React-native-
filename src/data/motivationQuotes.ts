export interface MotivationQuote {
  text: string;
  author: string;
}

// These are modern paraphrased motivation lines based on ideas associated
// with the listed thinkers. "Inspired by" avoids presenting paraphrases as
// their exact original quotations.
export const MOTIVATION_QUOTES: ReadonlyArray<MotivationQuote> = [
  { text: "Taking action is essential for success.", author: "Inspired by Pablo Picasso" },
  { text: "You only need to take the first step.", author: "Inspired by Martin Luther King Jr." },
  { text: "Choose long-term goals over temporary comfort.", author: "Inspired by Abraham Lincoln" },
  { text: "Small improvements compound into big results.", author: "Inspired by Robin Sharma" },
  { text: "Actions matter more than promises.", author: "Inspired by Benjamin Franklin" },
  { text: "Stop waiting and keep working.", author: "Inspired by Sam Levenson" },
  { text: "Get started instead of waiting for inspiration.", author: "Inspired by Stephen King" },
  { text: "Use your limited time meaningfully.", author: "Inspired by Steve Jobs" },
  { text: "Believe in your ability to make progress.", author: "Inspired by Theodore Roosevelt" },
  { text: "The best time to begin is now.", author: "Inspired by Chinese Proverb" },
  { text: "Hard work turns ideas into results.", author: "Inspired by Thomas Edison" },
  { text: "Treat challenges as opportunities to improve.", author: "Inspired by George Lorimer" },
  { text: "Knowledge becomes useful when applied.", author: "Inspired by Bruce Lee" },
  { text: "Spend less time debating values and more time practicing them.", author: "Inspired by Marcus Aurelius" },
  { text: "Obstacles can become part of the path forward.", author: "Inspired by Marcus Aurelius" },
  { text: "Self-control is an important form of freedom.", author: "Inspired by Epictetus" },
  { text: "Challenges can strengthen your thinking.", author: "Inspired by Seneca" },
  { text: "The way you spend each day shapes your life.", author: "Inspired by Annie Dillard" },
  { text: "Take action instead of waiting for perfect conditions.", author: "Inspired by William Butler Yeats" },
  { text: "Self-mastery is greater than controlling others.", author: "Inspired by Lao Tzu" },
  { text: "Use setbacks as opportunities to learn.", author: "Inspired by Dale Carnegie" },
];

let lastQuoteIndex = -1;

export function pickNextQuoteIndex(excludeIndex?: number): number {
  const total = MOTIVATION_QUOTES.length;
  if (total <= 1) return 0;

  const prev =
    excludeIndex !== undefined && excludeIndex >= 0
      ? excludeIndex
      : lastQuoteIndex;

  let next = Math.floor(Math.random() * (total - (prev >= 0 ? 1 : 0)));
  if (prev >= 0 && next >= prev) {
    next = (next + 1) % total;
  }

  lastQuoteIndex = next;
  return next;
}
