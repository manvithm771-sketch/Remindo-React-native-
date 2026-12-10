export interface MotivationQuote {
  text: string;
  author: string;
}

// These are modern paraphrased motivation lines based on ideas associated
// with the listed thinkers. "Inspired by" avoids presenting paraphrases as
// their exact original quotations.
export const MOTIVATION_QUOTES: ReadonlyArray<MotivationQuote> = [
  { text: "Taking action is essential for success.", author: "Pablo Picasso" },
  { text: "You only need to take the first step.", author: "Martin Luther King Jr." },
  { text: "Choose long-term goals over temporary comfort.", author: "Abraham Lincoln" },
  { text: "Small improvements compound into big results.", author: "Robin Sharma" },
  { text: "Actions matter more than promises.", author: "Benjamin Franklin" },
  { text: "Stop waiting and keep working.", author: "Sam Levenson" },
  { text: "Get started instead of waiting for inspiration.", author: "Stephen King" },
  { text: "Use your limited time meaningfully.", author: "Steve Jobs" },
  { text: "Believe in your ability to make progress.", author: "Theodore Roosevelt" },
  { text: "The best time to begin is now.", author: "Chinese Proverb" },
  { text: "Hard work turns ideas into results.", author: "Thomas Edison" },
  { text: "Treat challenges as opportunities to improve.", author: "George Lorimer" },
  { text: "Knowledge becomes useful when applied.", author: "Bruce Lee" },
  { text: "Spend less time debating values and more time practicing them.", author: "Marcus Aurelius" },
  { text: "Obstacles can become part of the path forward.", author: "Marcus Aurelius" },
  { text: "Self-control is an important form of freedom.", author: "Epictetus" },
  { text: "Challenges can strengthen your thinking.", author: "Seneca" },
  { text: "The way you spend each day shapes your life.", author: "Annie Dillard" },
  { text: "Take action instead of waiting for perfect conditions.", author: "William Butler Yeats" },
  { text: "Self-mastery is greater than controlling others.", author: "Lao Tzu" },
  { text: "Use setbacks as opportunities to learn.", author: "Dale Carnegie" },
  { text: "Never stop questioning. Curiosity keeps your mind growing.", author: "Albert Einstein" },
  { text: "Take thoughtful risks and have the courage to try.", author: "Ratan Tata" },
  { text: "Failure can teach you what success never could.", author: "J.K. Rowling" },
  { text: "Invest in yourself; your knowledge keeps paying you back.", author: "Warren Buffett" },
  { text: "When something matters enough, keep working through the obstacles.", author: "Elon Musk" },
  { text: "Stay curious and keep learning in a changing world.", author: "Sundar Pichai" },
  { text: "Talent needs discipline and hard work to reach its potential.", author: "Cristiano Ronaldo" },
  { text: "Stay focused on improving rather than seeking attention.", author: "Lionel Messi" },
  { text: "Respect the process and let consistent practice shape your performance.", author: "Sachin Tendulkar" },
  { text: "An investment in knowledge brings lasting value.", author: "Benjamin Franklin" },
  { text: "Great discoveries are built on the work of others.", author: "Isaac Newton" },
  { text: "Stay curious about the enormous possibilities of the universe.", author: "Carl Sagan" },
  { text: "Absorb useful knowledge, adapt it and make it your own.", author: "Bruce Lee" },
  { text: "Strength begins when you trust your ability to rise above difficulties.", author: "Swami Vivekananda" },
  { text: "Your actions should reflect the values you want the world to follow.", author: "Mahatma Gandhi" },
  { text: "Do what is right, even when nobody is watching.", author: "Marcus Aurelius" },
  { text: "Wonder about the universe, and never let your curiosity become small.", author: "Carl Sagan" },
  { text: "Time is valuable; spend it on things that make your life meaningful.", author: "Seneca" },
  { text: "Don't count the days; make every day count toward your dream.", author: "Muhammad Ali" },
  { text: "Your limits are often further away than you imagine.", author: "Usain Bolt" },
  { text: "Let your discipline speak louder than your talent.", author: "Cristiano Ronaldo" },
  { text: "Your time is limited; make your work meaningful.", author: "Steve Jobs" },
  { text: "Arise, awaken your strength, and refuse to give up before your goal.", author: "Swami Vivekananda" },
  { text: "It always seems impossible until determined people make it happen.", author: "Nelson Mandela" },
  { text: "Keep trying; every failed attempt can teach you a better way.", author: "Thomas Edison" },
  { text: "Your setbacks do not decide your future; your response does.", author: "J.K. Rowling" },
  { text: "Don't wait for perfect conditions; begin with what you have.", author: "Henry Ford" },
  { text: "Your past does not have to limit the person you become.", author: "Maya Angelou" },
  { text: "Take the chance, do the work, and have the courage to stand by your decisions.", author: "Ratan Tata" },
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
