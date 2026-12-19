import { at, ink, mix, travel } from "./design";
import type { Fare, City } from "./fares";

const { bg, code, line: shade, surface2: roof, muted: sky, faint: stone, text: paper } = ink;

// Other prints in the same fictional railway series. Keep all three
// winning fares and the three stack covers on their daylight editions.
export function edition(fare: Fare) {
  if (fare.no < 4 || fare.price < 27) return 0;
  // Stagger the views along the two sides of the opening.
  const index = (fare.no - 1) % 20;
  const row = Math.floor((fare.no - 1) / 20);
  const plates = [0, 2, 1, 0, 2, 0, 1, 2, 3, 0, 1, 0, 2, 0, 1, 0, 2, 1, 3, 0];
  return plates[(index + row * 3) % 20];
}

function Dial({ seconds }: { seconds?: number }) {
  return (
    <>
      <circle r={110} fill={bg} stroke={sky} strokeWidth={3} />
      <circle r={98} fill={paper} />
      {Array.from({ length: 60 }, (_, i) => (
        <path
          key={i}
          d={i % 5 ? "M0 -92V-87" : "M0 -92V-75"}
          stroke={bg}
          strokeWidth={i % 5 ? 2 : 6}
          transform={`rotate(${i * 6})`}
        />
      ))}
      <path d="M0 -70V0L51 -29" stroke={bg} strokeWidth={8} fill="none" />
      <circle r={10} fill={code} />
      <circle r={4} fill={stone} />

      {seconds !== undefined ? (
        <path d="M0 -80V20" stroke={shade} strokeWidth={2} transform={`rotate(${seconds * 6})`} />
      ) : null}
    </>
  );
}

function Clock() {
  return (
    <>
      <path fill={roof} d="M0 0H320V288H0Z" />
      <path fill={stone} d="M0 0H320L160 88Z" />
      <path
        fill={code}
        d="M0 0L153 46L319 0V17L160 60L0 17ZM0 151L17 111H42L151 63L82 157ZM320 151L303 111H278L169 63L238 157Z"
      />
      <g transform="translate(160 104)">
        <Dial />
      </g>
    </>
  );
}
function Marina() {
  return (
    <>
      <path fill={stone} d="M0 83L54 90L102 75L142 100L212 63L320 74V288H0Z" />
      <path fill={shade} d="M0 122L83 100L152 113L240 92L320 109V155H0Z" />
      <path fill={sky} d="M0 120H320V288H0Z" />
      <path
        fill={paper}
        d="M136 19V125L52 116Q112 98 136 19ZM145 29L189 114L145 124ZM244 69L209 123L244 127ZM250 78L269 125H250Z"
      />
      <path stroke={bg} strokeWidth={3} d="M140 11V139M247 63V137" />
      <path fill={bg} d="M52 126L197 132L161 141H91ZM215 132H278L267 139H229ZM0 119H15V82H33V91H46V146H0Z" />
      <path stroke={paper} strokeWidth={2} d="M47 140H78M101 144H163M88 148H129M213 144H282" />
    </>
  );
}
function Ridges() {
  return (
    <>
      <path fill={stone} d="M0 61L53 48L72 57L129 8L210 79L256 49L320 58V164H0Z" />
      <path fill={paper} d="M79 52L129 8L191 62L148 48L144 55L125 37L102 59L111 39Z" />
      <path fill={shade} d="M0 116L41 90L79 109L140 87L170 96L251 65L320 32V178H0Z" />
      <path fill={bg} d="M0 73L164 149L320 118V155H0Z" />
      {[13, 31, 51, 66, 86, 109, 123, 178, 214, 237, 251, 275, 293, 311].map((x, i) => (
        <path
          key={x}
          fill={code}
          d="M-17 1L-7 -21H-14L-4 -42H-10L0 -72L10 -42H4L14 -21H7L17 1Z"
          transform={`translate(${x} 153) scale(${0.48 + ((i * 7) % 11) / 11})`}
        />
      ))}
    </>
  );
}
function Roof() {
  return (
    <>
      <path fill={stone} d="M0 121H320V173H0Z" />
      <g fill="none" stroke={code}>
        <path d="M-39 153A199 164 0 0 1 359 153M-22 147A182 142 0 0 1 342 147M0 68H320" strokeWidth={6} />
        <path
          d="M-10 52H330M0 56L160 -27L320 56M0 39L160 81L320 39M32 136L78 12M106 136L123 0M219 136L211 0M284 136L242 12"
          strokeWidth={3}
        />
      </g>
      <path fill={roof} d="M0 152V97H21V91H87V133H135V124H170V140H216V97H264V120H320V176Z" />
      <path stroke={paper} strokeDasharray="4 6" strokeWidth={6} d="M24 99H81M218 108H261" />
      <path fill={code} d="M0 0H29V89L75 149H51L23 118V155H0ZM320 0H291V89L245 149H269L297 118V155H320Z" />
    </>
  );
}
export function Scene({ city, version }: { city: City; version: number }) {
  if (version === 3) return <Clock />;
  if (city === "Nice") return <Marina />;
  return city === "Paris" || version === 1 ? <Roof /> : <Ridges />;
}
// The same clock the train passes in window three. Pull back down the
// platform as the note moves from Android to Windows.
export function Station({ seconds }: { seconds: number }) {
  const k = mix(1.08, 0.81, travel(seconds / 7));
  return (
    <svg aria-hidden="true" width={232} height={360} viewBox="0 0 232 360" style={at(0, 0)}>
      <rect width={232} height={360} fill={shade} />
      <path fill={stone} d="M0 0H232V249H0Z" />
      <path fill={sky} d="M0 47L116 117L232 47V249H0Z" />
      <g stroke={roof} fill="none">
        <path d="M-8 0L116 117L240 0M-8 40L116 123L240 40M-8 76L116 133L240 76" strokeWidth={4} />
        <path d="M34 2L116 116L198 2M-5 13L116 139L237 13M-6 118H237" strokeWidth={2} />
        <path
          d="M-18 198V153A134 134 0 0 1 250 153V198M-3 198V153A119 119 0 0 1 235 153V198"
          strokeWidth={6}
        />
      </g>
      <path fill={bg} d="M0 14H232V29H0ZM109 21H123V90H109ZM0 167L52 212H180L232 167V247H0Z" />
      <g transform={`translate(116 ${mix(146, 133, travel(seconds / 7))}) scale(${k})`}>
        <Dial seconds={seconds} />
      </g>
      <path fill={roof} d="M0 234H232V282H0Z" />
      <path fill={code} d="M0 242H232V247H0ZM0 267H232V311H0Z" />
      <g transform={`translate(${(seconds * 177) % 172} 0)`}>
        {[-2, -1, 0, 1].map((n) => (
          <g key={n} transform={`translate(${n * 172} 0)`}>
            <rect x={3} y={250} width={166} height={48} rx={5} fill={paper} />
            <path stroke={bg} strokeWidth={17} strokeDasharray="14 6" d="M16 269H150" />
            <path stroke={shade} strokeWidth={3} d="M3 285H169" />
            <path fill={code} d="M7 260H11V279H7ZM155 260H160V279H155Z" />
          </g>
        ))}
      </g>
      <path fill={code} d="M0 305H232V310H0ZM0 340H232V360H0Z" />
      <path stroke={stone} strokeWidth={2} d="M0 303H232M0 324H232M0 334H232" />
      <path strokeWidth={2} stroke={bg} strokeDasharray="5 12" d="M0 314H232" />
    </svg>
  );
}
