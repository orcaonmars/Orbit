import { memo, useId } from "react";
import { ink } from "./design";

const { text: paper, muted: sky, faint: stone, line: shade, surface2: roof, bg, code, sun } = ink;
const { sin, cos } = Math;

function Fourviere() {
  return (
    <g transform="translate(229 36)" fill={shade}>
      {/* Paired towers, nave, roof lights, terrace. */}
      <path d="M-36 132V108H4V81H12V63H51L65 47H114L129 64H147V131Z" />
      <path d="M2 86V51H6L10 32 14 51H18V86M8 33V24H11V33M6 28H14" stroke={shade} strokeWidth={2} />
      {[30, 50, 121, 141].map((x, i) => (
        <g key={x} transform={"translate(" + x + " " + (i === 1 || i === 2 ? 0 : 3) + ")"}>
          <path d="M-9 101V52L-11 49V42H-8L-2 22L0 13L3 25L8 42H11V49L9 52V101Z" />
          <path d="M-3 16H4M0 10V23" stroke={shade} strokeWidth={1.7} />
          <path d="M-4 55V73M4 55V73M-4 77V89M4 77V89M-9 45H9" stroke={stone} strokeWidth={2.6} />
        </g>
      ))}
      <path d="M66 67H110M65 91H111" fill="none" stroke={stone} strokeWidth={2} />
      <path d="M66 81H110" stroke={stone} strokeWidth={13} strokeDasharray="4 6" />
      <path d="M-6 117V103H21V90H36V103H88V99H103V108H145L153 92H170V117Z" fill={roof} />
      <path d="M8 111H88M144 109H159" stroke={stone} strokeWidth={5} strokeDasharray="3 6" />
    </g>
  );
}

function Birds({ t }: { t: number }) {
  return (
    <g fill={bg}>
      {[
        [450, 85, 1.02],
        [415, 104, 0.83],
        [446, 120, 0.64],
        [485, 114, 0.85],
        [499, 72, 0.52],
        [521, 94, 0.58],
      ].map(([x, y, k], i) => {
        const px = x + 20 * t + 3 * cos(i + 2 * t),
          py = y - 4 * t + 4 * sin(i + t * 1.4);
        const height = 4.5 * cos(i * 2 + t * 5.4) + 6;
        return (
          <path
            key={i}
            transform={`translate(${px} ${py}) scale(${k}) rotate(${sin(t + i) * 12})`}
            d={`M-15 ${-height}Q-6 ${-height - 2} 0 0 Q6 ${-height - 3} 14 ${-height} Q6 ${2 - height} 0 5 Q-6 ${2 - height} -15 ${-height}`}
          />
        );
      })}
    </g>
  );
}

// Windows on the quay. Repeat the print blocks, vary chimneys, shutters,
// widths and rooflines. Only their silhouettes move with the near hill.
const Quay = memo(function Quay() {
  const sash = useId();
  return (
    <g>
      <defs>
        <pattern id={sash} patternUnits="userSpaceOnUse" width="10" height="14">
          <rect x="2" y="3" width="3.4" height="6" fill={sky} />
        </pattern>
      </defs>
      {Array.from({ length: 46 }, (_, i) => {
        const x = -175 + i * 37;
        const top = 202 + 86 * Math.exp(-(((x - 548) / 276) ** 2)) + ((i * 23) % 31);
        const width = i % 4 === 3 ? 42 : 39;
        const peak = i % 5 === 1 ? -16 : i % 3 === 2 ? -5 : -9;
        return (
          <g key={i} transform={`translate(${x} ${top})`}>
            <path fill={i % 3 === 0 ? roof : bg} d={`M0 132V0L7 ${peak}H${width - 7}L${width} 0V132Z`} />
            <path
              fill={code}
              d={`M0 0L7 ${peak}H15V${peak - 6}H19V${peak}H${width - 8}L${width} 0ZM0 4H${width}V6H0Z`}
            />
            <path
              fill={"url(#" + sash + ")"}
              opacity={0.42 + 0.18 * (i % 4)}
              d={`M8 12H${width - 3}V94H8Z`}
            />
            <path fill={code} d="M-1 0L6 -8V146H-1Z" />
          </g>
        );
      })}
      <g fill={code}>
        {[93, 121, 173, 208, 406, 420, 444, 481, 614, 625, 652, 731, 817, 1134, 1211].map((x, i) => (
          <path
            key={x}
            transform={`translate(${x} 336) scale(${1 + (i % 4) * 0.2})`}
            d="M-2 0V-11C-11 -12 -9 -34 0 -44C10 -31 9 -12 2 -11V0Z"
          />
        ))}
      </g>
      <path d="M-240 323H1580V444H-240Z" fill={roof} />
      <path d="M-240 338H1580" stroke={stone} strokeWidth={2} />
    </g>
  );
});

function River({ t, sunX, drift }: { t: number; sunX: number; drift: number }) {
  // A tapered column of broken light follows the sun. The printed edges
  // shear, rather than fading on and off in a repeating noise texture.
  return (
    <>
      <path fill={stone} d="M-1200 340H2600V1400H-1200Z" />
      <path fill={sky} d="M-720 341H2340L1360 414H-280Z" />
      <path fill={shade} d="M-280 343H260L388 360H118L186 370H-280ZM1360 345H817L754 364H966L866 380H1360Z" />
      {Array.from({ length: 34 }, (_, i) => {
        const y = 368 + i * 8 + i * i * 0.135;
        const x = sunX + sin(i * 31 + t * 2.28) * 22 + sin(i * 19 + t * 1.35) * 11;
        const half = 32 + ((i * 29) % 51) + 0.16 * (y - 394) + cos(i + t * 2.15) * 9;
        const height = 1.5 + i * 0.19;
        return (
          <path
            key={i}
            fill={i % 5 === 3 ? sky : paper}
            d={`M${x - half} ${y}l12 ${height}h${half * 2 - 35}l20 ${-height}Z`}
          />
        );
      })}
      <g stroke={roof} fill="none">
        {Array.from({ length: 24 }, (_, i) => {
          const y = 420 + i * 12;
          const offset = Math.sin(2.6 * t + i) * 12;
          const left = 72 + ((i * 31) % 314) - drift * 0.05;
          const right = 840 - ((i * 37) % 160) + drift * 0.021;
          return (
            <path
              key={i}
              strokeWidth={(i % 3) + 1}
              d={`M${left + offset} ${y}h${24 + ((i * 73) % 141)}m-208 0h-60M${right + offset} ${y}h${51 + ((i * 42) % 112)}m92 0h102`}
            />
          );
        })}
      </g>
    </>
  );
}

function Bridge({ track }: { track: number }) {
  const span = useId();
  const x = -(track % 180);
  return (
    <g>
      <defs>
        <g id={span}>
          <path fill={code} d="M-1 381H181V530H156V514H161V484A71 71 0 0 0 19 484V514H24V530H-1Z" />
          <path fill={bg} d="M1 412H80A74 74 0 0 0 13 484V510H1ZM179 412H100Q161 420 169 482V510H179Z" />
          <path
            d="M14 483A76 76 0 0 1 166 483M-19 501H19M-20 509H19"
            fill="none"
            stroke={shade}
            strokeWidth={2.5}
          />
          <path d="M-23 520H24" stroke={stone} strokeWidth={2} />
          <path
            fill={code}
            d="M-52 528H66L36 536H-26ZM-68 544H28L61 548H-24ZM-47 558H22L7 564H-36ZM-16 577H34L51 582H-31Z"
          />
        </g>
      </defs>
      {Array.from({ length: 10 }, (_, i) => (
        <use key={i} href={"#" + span} x={x + (i - 1) * 180} />
      ))}
      <path fill={code} d="M-360 372H1620V404H-360Z" />
      <path stroke={stone} strokeWidth={2} d="M-360 382H1620M-360 399H1620" />
      <path stroke={paper} strokeWidth={4} strokeDasharray="2 7" d={`M${x - 360} 390h2070`} />
    </g>
  );
}

function Express({ nose }: { nose: number }) {
  const car = useId();
  return (
    <g transform={`translate(${nose} 318)`}>
      <defs>
        <g id={car}>
          <path fill={code} d="M-186 11H0V51H-186Z" />
          <path fill={paper} d="M-182 4Q-182 1 -175 1H-10Q-4 1 -4 5V44H-182Z" />
          <path fill={roof} d="M-182 33H-4V37H-182Z" />
          <path stroke={bg} strokeWidth={12} strokeDasharray="12 5" d="M-162 18H-31" />
          <path fill={bg} d="M-175 12H-169V26H-175ZM-18 12H-12V26H-18Z" />
          <path stroke={stone} fill="none" strokeWidth={1.5} d="M-179 42V6H-165V42M-21 42V6H-7V42" />
        </g>
      </defs>
      {Array.from({ length: 11 }, (_, i) => (
        <use href={"#" + car} x={-206 - 186 * i} key={i} />
      ))}
      <path fill={code} d="M-207 8H-119Q-79 8 -59 19L-2 44L-12 51H-207Z" />
      <path
        fill={paper}
        d="M-205 6Q-205 1 -201 1H-113Q-85 1 -70 7T-31 25Q-18 30 -6 37L0 42Q-6 44 -35 44H-205Z"
      />
      <path fill={bg} d="M-205 33H-43L-18 37H-205ZM-86 9Q-71 9 -66 12L-48 22H-65Z" />
      <path fill={roof} d="M-28 34L-18 35L-11 38H-19Z" />
      <path stroke={bg} strokeWidth={12} strokeDasharray="12 5" d="M-198 18H-135" />
      <path stroke={sky} strokeWidth={2} strokeDasharray="9 8" d="M-197 14H-137" />
      <path fill={shade} d="M-207 0L-199 -4H-162L-156 0Z" />
      <path fill={bg} d="M-118 10H-110V24H-118Z" />
      <path stroke={stone} strokeWidth={1.5} fill="none" d="M-122 43V6H-105V43M-132 1V44" />
      <path fill={stone} d="M-101 26H-74L-55 30H-84Z" />
      <path fill={code} d="M-225 50V54H-199V48ZM-139 47V54H-103V50Z" />
    </g>
  );
}

function Line({ track }: { track: number }) {
  const offset = (track + 148) % 340;
  return (
    <g stroke={code} strokeWidth={2.3} fill="none">
      {Array.from({ length: 6 }, (_, i) => (
        <g key={i} transform={`translate(${i * 340 - offset} 0)`}>
          <path d="M-4 373V265H3V373ZM0 266H62M46 267L0 301M26 281H78M0 281H26" strokeWidth={3} />
          <path d="M0 274Q164 300 340 274M30 285V296M178 287V296M286 281V296" strokeWidth={1.4} />
          <path d="M6 289H22M8 286H19M6 283H22" strokeWidth={3} />
        </g>
      ))}
      <path d="M-560 296H1600" />
    </g>
  );
}

export type View = {
  t?: number;
  track?: number;
  nose?: number;
  sunX?: number;
  sunY?: number;
  hill?: number;
};

// The print and the film share one world. Its plates have independent
// positions, from the sun at infinity to the wires on this bank.
export const Lyon = memo(function Lyon({
  t = 0,
  track = 0,
  nose = 716,
  sunX = 636,
  sunY = 148,
  hill = 0,
}: View) {
  const arch = useId();
  const hillX = hill - track * 0.026;
  return (
    <>
      <path fill={sky} d="M-1600 -1200H2600V1600H-1600Z" />
      <path d="M-400 -840H1480V102H-400Z" fill={stone} />
      <circle fill={sun} cx={sunX} cy={sunY} r="111" />
      <g fill={paper} transform={`translate(${-5 * t} 0)`}>
        <path d="M49 94H157L178 100H42ZM121 80H245L234 85H133ZM375 48H581L554 52H352Z" />
        <path d="M493 126H588L571 131H508ZM607 97H804L821 102H573ZM772 75H1117V81H746Z" />
        <path d="M-260 32H116L69 37H-260ZM681 177H948L971 183H694Z" />
      </g>
      <Birds t={t} />
      <g transform={`translate(${-track * 0.009} 0)`}>
        <path
          fill={stone}
          d="M-460 215L134 164L196 189L320 152L478 201L579 174L623 185L705 157L769 164L844 129L907 136L1000 111L1032 116L1432 44V363H-460Z"
        />
        <path
          fill={shade}
          d="M-640 148L88 194L210 176L307 207L392 197L493 235L601 211L653 221L746 209L888 161L943 175L1023 148L1424 179V376H-640Z"
        />
        <path fill={stone} d="M621 242L742 214L851 185L749 227L693 241L556 279Z" />
        <path fill={stone} d="M66 174L182 168L220 190L270 213L150 224Z" />
      </g>
      <g transform={`translate(${hillX} 0)`}>
        <path
          fill={shade}
          d="M-560 108L45 131L148 143L281 130L364 142L527 263L638 283L788 250L1112 180L1560 202V360H-560Z"
        />
        <Fourviere />
        <path fill={roof} d="M-360 167L218 155L368 150L472 234L585 284L756 253L1010 212L1592 144V370H-360Z" />
        <path fill={stone} d="M329 157L397 176L493 239L525 259L467 241L399 189L356 175Z" />
        <path fill={shade} d="M298 237V196H313V187H330V207H353V200H369V217H387V252Z" />
        <path stroke={sky} strokeWidth={5} strokeDasharray="4 7" d="M202 173H296M213 186H285" />
      </g>
      <g transform={`translate(${-track * 0.085} 0)`}>
        <Quay />
      </g>
      <River t={t} sunX={sunX} drift={track} />
      <Bridge track={track} />
      <Express nose={nose} />
      <Line track={track} />
      <defs>
        <g id={arch}>
          <path fill={code} d="M-290 531L25 516L113 551L215 569L189 580L327 601H-290Z" />
          <path fill={code} d="M-40 612L312 587L383 615L522 611L586 661H-180Z" />
        </g>
      </defs>
      <use href={"#" + arch} x={-track * 1.88} />
      <use href={"#" + arch} transform={`translate(${1008 + track * 1.02} 0) scale(-1 1)`} />
    </>
  );
});
