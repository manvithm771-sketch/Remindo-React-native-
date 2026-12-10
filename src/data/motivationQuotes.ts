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
  { text: "Never stop questioning. Curiosity keeps your mind growing.", author: "Inspired by Albert Einstein" },
  { text: "Take thoughtful risks and have the courage to try.", author: "Inspired by Ratan Tata" },
  { text: "Failure can teach you what success never could.", author: "Inspired by J.K. Rowling" },
  { text: "Invest in yourself; your knowledge keeps paying you back.", author: "Inspired by Warren Buffett" },
  { text: "When something matters enough, keep working through the obstacles.", author: "Inspired by Elon Musk" },
  { text: "Stay curious and keep learning in a changing world.", author: "Inspired by Sundar Pichai" },
  { text: "Talent needs discipline and hard work to reach its potential.", author: "Inspired by Cristiano Ronaldo" },
  { text: "Stay focused on improving rather than seeking attention.", author: "Inspired by Lionel Messi" },
  { text: "Respect the process and let consistent practice shape your performance.", author: "Inspired by Sachin Tendulkar" },
  { text: "An investment in knowledge brings lasting value.", author: "Inspired by Benjamin Franklin" },
  { text: "Great discoveries are built on the work of others.", author: "Inspired by Isaac Newton" },
  { text: "Stay curious about the enormous possibilities of the universe.", author: "Inspired by Carl Sagan" },
  { text: "Absorb useful knowledge, adapt it and make it your own.", author: "Inspired by Bruce Lee" },
  { text: "Strength begins when you trust your ability to rise above difficulties.", author: "Inspired by Swami Vivekananda" },
  { text: "Your actions should reflect the values you want the world to follow.", author: "Inspired by Mahatma Gandhi" },
  { text: "Do what is right, even when nobody is watching.", author: "Inspired by Marcus Aurelius" },
  { text: "Wonder about the universe, and never let your curiosity become small.", author: "Inspired by Carl Sagan" },
  { text: "Time is valuable; spend it on things that make your life meaningful.", author: "Inspired by Seneca" },
  { text: "Don't count the days; make every day count toward your dream.", author: "Inspired by Muhammad Ali" },
  { text: "Your limits are often further away than you imagine.", author: "Inspired by Usain Bolt" },
  { text: "Let your discipline speak louder than your talent.", author: "Inspired by Cristiano Ronaldo" },
  { text: "Your time is limited; make your work meaningful.", author: "Inspired by Steve Jobs" },
  { text: "Arise, awaken your strength, and refuse to give up before your goal.", author: "Inspired by Swami Vivekananda" },
  { text: "It always seems impossible until determined people make it happen.", author: "Inspired by Nelson Mandela" },
  { text: "Keep trying; every failed attempt can teach you a better way.", author: "Inspired by Thomas Edison" },
  { text: "Your setbacks do not decide your future; your response does.", author: "Inspired by J.K. Rowling" },
  { text: "Don't wait for perfect conditions; begin with what you have.", author: "Inspired by Henry Ford" },
  { text: "Your past does not have to limit the person you become.", author: "Inspired by Maya Angelou" },
  { text: "Take the chance, do the work, and have the courage to stand by your decisions.", author: "Inspired by Ratan Tata" },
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
