export type City = "Lyon" | "Nice" | "Paris";
export type Fare = { no: number; city: City; price: number; arrival: string };

export const question = "Find the 3 cheapest train fares.";
export const task = "Plan a day in Lyon";
export const guidance = "Start at the station at 14:00.";

// The answer and the printable fixtures below always come from the same ordered set.
const stops: City[] = ["Nice", "Paris", "Lyon"];
function fare(no: number): Fare {
  if (no === 37) return { no, city: "Lyon", price: 17, arrival: "14:00" };
  if (no === 98) return { no, city: "Nice", price: 21, arrival: "15:20" };
  if (no === 164) return { no, city: "Paris", price: 26, arrival: "18:05" };
  const hour = String(7 + ((no * 5) % 15)).padStart(2, "0");
  const minute = String(5 * ((no * 7) % 12)).padStart(2, "0");
  return {
    no,
    city: stops[no <= 3 ? (no + 1) % 3 : (no * 13 + Math.floor(no / 7)) % 3],
    price: 27 + ((no * 23) % 61),
    arrival: hour + ":" + minute,
  };
}
export const fares = Array.from({ length: 200 }, (_, i) => fare(i + 1));
export const lowest = [...fares].sort((a, b) => a.price - b.price).slice(0, 3);
