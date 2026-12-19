import { memo, useId } from "react";
import { AbsoluteFill, useCurrentFrame } from "remotion";
import { at, between, digits, ink, title } from "./design";
import { fares, type City, type Fare } from "./fares";

// Original railway prints for the fictional attachments. Draw at double the
// logical size of a ticket so the bridge rail and skyline survive a close-up.
const { text: paper, muted: sky, faint: stone, line: shade, surface2: roof, bg, code } = ink;

function Lyon() {
  return (
    <>
      <path
        fill={stone}
        d="M0 100L22 103 67 92 100 106 129 101 155 108 186 98 207 96 230 87 242 92 289 74 320 61V216H0Z"
      />
      <path fill={shade} d="M0 73Q52 76 117 114T220 136L320 100V189H0Z" />
      {/* Fourvière towers, terraces and chimneys */}
      <g fill={shade}>
        <path d="M18 81V45H21L24 34 27 45H30V56H34L42 49H63L69 56H75V45H78L81 34 84 45H87V92Z" />
        <path d="M26 76V40H30L32 33 34 40H37V66H67V40H70L72 33 74 40H77V83Z" />
        <path d="M100 103V79H108V82H117V90H122V81H126V92H136L142 96V111Z" />
        <path d="M0 69H20V93H0ZM91 78H94V88H91ZM150 132V99H163V114H175V128H192V145Z" />
      </g>
      <path
        fill={stone}
        d="M22 53H25V65H22ZM79 53H82V65H79ZM40 65H43V73H40ZM49 65H52V73H49ZM58 65H61V73H58Z"
      />
      <path fill={roof} d="M0 95L55 101 77 112H103L146 137 218 145 259 109 320 91V167H0Z" />
      <path
        fill={bg}
        d="M0 111H12V101L22 94 32 101V116H40V110H58V132H64V118L76 109 89 118V131H94V120H104V112H108V120H119V135H131V140H145V130H158V155H0Z"
      />
      <path
        fill={bg}
        d="M217 148V132H235V125L246 117 257 125V137H264V107H270V97H274V107H287V130H291V107H299V100H309V92H320V149Z"
      />
      <path
        stroke={sky}
        strokeWidth="3"
        strokeDasharray="3 6"
        d="M18 110h12M18 118h12M44 117h14M69 125h18M69 132h18M99 128h19M99 136h19M241 132h16M270 114h15M270 124h15M297 117h18"
      />
    </>
  );
}

function Paris() {
  return (
    <>
      <path
        fill={stone}
        d="M0 124H35V115H78V110H102V124H140V103H151V113H172V124H208V114H242V121H272V116H299V113H320V173H0Z"
      />
      <g fill={shade}>
        <path
          fillRule="evenodd"
          d="M238 12H242Q244 75 253 100T279 151H262Q240 104 218 151H201Q225 116 230 86T238 12ZM240 57L234 105H246Z"
        />
        <path d="M217 112H263V118H217ZM227 83H253V88H227ZM236 25H244V27H236Z" />
        <path d="M0 151V90H35V93H60V123H92V103H99V110H120V128H143V120H158V91H163V117H183V150Z" />
      </g>
      <path
        fill={bg}
        d="M0 85H12V74H18V85H20L25 98V112H55V108H64V104H71V108H75V121H92V139H121V125L126 117H146L152 125V136H173V130H184V144H275V125L281 118H295V101H300V118H312L320 128V151H0Z"
      />
      <path
        stroke={sky}
        strokeWidth={3}
        strokeDasharray="3 7"
        d="M5 104H22M39 121H75M39 130H75M128 129H148M280 130H316M280 139H316"
      />
    </>
  );
}

function Nice() {
  return (
    <>
      <path fill={stone} d="M0 124L66 118 158 72 185 79 212 65 224 69 265 54 320 69V176H0Z" />
      <path fill={shade} d="M0 150L98 117 123 118 168 97 192 105 240 88 288 110 320 113V176H0Z" />
      <path fill={roof} d="M107 143L158 108 202 134 235 116 247 119 276 107 320 102V171H0Z" />
      <g fill={bg}>
        <path d="M0 150H8V132H20V127H39V135H48V117H63V121H90V137H110V145H222V130H236V116H253V139H267V111H298V136H320V166H0Z" />
        <path d="M26 154Q59 97 54 58H58Q68 110 42 154Z" />
        <path d="M58 63Q20 80 17 108Q9 79 39 62Q4 66 -7 84Q-1 45 46 56Q25 31 7 38Q25 18 51 43Q45 15 33 10Q58 10 58 49Q75 12 102 20Q75 31 65 52Q103 33 117 61Q95 51 71 60Q108 61 106 90Q96 72 68 67Q83 79 77 104Q72 79 58 63Z" />
      </g>
      <path
        stroke={sky}
        strokeWidth="3"
        strokeDasharray="3 6"
        d="M64 126H90M64 136H90M242 123H253M274 120H296M274 130H296"
      />
    </>
  );
}

function Viaduct({ nose }: { nose: number }) {
  return (
    <>
      {/* River and the negative space beneath the spans */}
      <path fill={stone} d="M0 167H320V288H0Z" />
      <path fill={shade} d="M0 171H320V215H0Z" />
      <path fill={roof} d="M0 221H94L135 224H19L41 229H0ZM320 221H256L248 224H290L278 231H320Z" />
      <path
        fill={paper}
        d="M102 228H210L220 231H87ZM124 237H225L205 241H93ZM100 247H176L157 250H83ZM142 257H229L206 261H121ZM95 268H201L191 272H119ZM123 279H170L202 282H95Z"
      />
      <path
        stroke={roof}
        strokeWidth="2"
        d="M52 233H98M219 238H289M30 248H72M216 266H307M5 263H81M38 270H96M181 249H245M72 281H118M239 281H318"
      />
      <g fill={code}>
        {[-32, 48, 128, 208, 288].map((x) => (
          <path
            key={x}
            transform={"translate(" + x + " 0)"}
            d="M0 181H80V241H71V229H67V222A27 27 0 0 0 13 222V229H9V241H0Z"
          />
        ))}
        <path d="M0 177H320V185H0Z" />
        <path d="M0 238H50L64 246H16L101 251 20 259 58 272 153 288H0ZM320 236L258 239 233 245H306L244 251 300 255 255 260 310 267 212 288H320Z" />
      </g>
      <path stroke={stone} strokeWidth="2" d="M0 185H320M46 230h12M118 230h20M198 230h20M278 230h18" />
      {/* The engines share one track across the three editorial crops. */}
      <g transform={`translate(${nose - 261} 0)`}>
        {nose > 261 ? (
          <g>
            <path fill={code} d="M-1040 154H1V174H-1040Z" />
            <path fill={paper} d="M-1040 152H1V173H-1040Z" />
            <path stroke={bg} strokeWidth={5} strokeDasharray="7 3" d="M-6 161H-1040" />
            <path stroke={shade} strokeWidth={2} d="M-1040 168H1" />
            <path stroke={code} strokeWidth={21} strokeDasharray="3 68" d="M-4 162.5H-1040" />
          </g>
        ) : null}
        <path fill={code} d="M0 156H209Q226 156 237 162L263 174H0Z" />
        <path fill={paper} d="M0 152H210Q224 152 236 159L261 173H0Z" />
        <path fill={code} d="M218 156H229L242 164H232ZM65 152H68V173H65ZM136 152H139V173H136Z" />
        <path stroke={bg} strokeWidth="5" strokeDasharray="7 3" d="M4 161H61M74 161H131M144 161H210" />
        <path stroke={shade} strokeWidth="2" d="M0 168H246" />
      </g>
      <path
        fill="none"
        stroke={code}
        strokeWidth="2"
        d="M0 149H320M14 174V141H49M279 174V142H311M90 141V174M90 142H124M221 175V142H186"
      />
      <path stroke={paper} strokeWidth="1" d="M0 178H320" />
      <path stroke={paper} opacity={0.6} strokeWidth="2" strokeDasharray="1 6" d="M0 181H320" />
    </>
  );
}

export const Print = memo(function Print({
  city,
  edge = "Mid",
  nose = 261,
}: {
  city: City;
  edge?: "Min" | "Mid" | "Max";
  nose?: number;
}) {
  const id = useId();
  const sunX = city === "Lyon" ? 208 : city === "Paris" ? 124 : 146;
  return (
    <svg
      aria-hidden="true"
      width="100%"
      height="100%"
      viewBox="0 0 320 288"
      preserveAspectRatio={`x${edge}YMid slice`}
      style={{ display: "block" }}
    >
      <defs>
        <pattern id={id} width="6" height="6" patternUnits="userSpaceOnUse">
          <path stroke={bg} d="M0 0H6" />
        </pattern>
      </defs>
      <path fill={sky} d="M0 0H320V288H0Z" />
      <path fill={"url(#" + id + ")"} opacity=".35" d="M0 0H320V136H0Z" />
      <circle cx={sunX} cy="80" r="56" fill={city === "Lyon" ? ink.sun : paper} />
      <path
        fill="none"
        stroke={paper}
        strokeWidth="2"
        d="M111 41h53M125 35h24M208 62h79M246 56h55M72 83h81"
      />
      <path
        d="M120 65q5-1 8 4 3-5 9-5M144 56q4 0 6 3 2-3 6-3M105 53q4-1 7 3 2-4 6-4"
        fill="none"
        stroke={bg}
        strokeWidth="2"
      />
      {city === "Lyon" ? <Lyon /> : city === "Paris" ? <Paris /> : <Nice />}
      <Viaduct nose={nose} />
    </svg>
  );
});

// Logical 160 × 232. The edge cuts and perforation live in the saved image,
// so the price and time never change between the hero, viewer and demo folder.
export function Ticket({
  fare,
  nose = 261,
  punch = 0,
  reveal = 1,
}: {
  fare: Fare;
  nose?: number;
  punch?: number;
  reveal?: number;
}) {
  return (
    <div
      style={{
        width: 160,
        height: 232,
        background: paper,
        color: bg,
        overflow: "hidden",
        borderRadius: 10,
        clipPath: "path('M0 0H160V138A6 6 0 0 0 160 150V232H0V150A6 6 0 0 0 0 138Z')",
      }}
    >
      <div style={{ height: 144 }}>
        <Print city={fare.city} nose={nose} />
      </div>
      {reveal > 0 ? (
        <div style={{ opacity: reveal }}>
          <div style={{ ...between, ...at(12, 152), width: 136 }}>
            <span style={title(34)}>{fare.city}</span>
            <span style={{ ...digits, fontSize: 24, fontWeight: 600, lineHeight: "32px" }}>
              €{fare.price}
            </span>
          </div>
          <div style={{ ...at(12, 196), width: 136, borderTop: "1px dashed " + stone }} />
          {punch > 0 ? (
            <svg aria-hidden="true" width={160} height={8} style={at(0, 192)}>
              {Array.from({ length: 32 }, (_, i) => (
                <circle
                  key={i}
                  cx={2.5 + 5 * i}
                  cy={4.5}
                  r={Math.min(1, Math.max(0, punch * 32 - i)) * 1.2}
                  fill={bg}
                />
              ))}
            </svg>
          ) : null}
          <div
            style={{
              ...between,
              ...at(12, 204),
              width: 136,
              fontSize: 13,
              fontWeight: 500,
              lineHeight: "17px",
            }}
          >
            <span>Arrival</span>
            <span style={digits}>{fare.arrival}</span>
          </div>
        </div>
      ) : null}
    </div>
  );
}

export function DemoFares() {
  const index = useCurrentFrame();
  return (
    <AbsoluteFill style={{ background: bg, fontFamily: "Geist" }}>
      <div style={{ ...at(0, 0), scale: 5, transformOrigin: "top left" }}>
        <Ticket fare={fares[index]} />
      </div>
    </AbsoluteFill>
  );
}
