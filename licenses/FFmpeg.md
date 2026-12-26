# FFmpeg

Builds that include the optional TrueHD and DTS decoder contain FFmpeg n6.0.1 (https://ffmpeg.org), used under the GNU Lesser General Public License 2.1 or later. The licence text is inside those builds at `assets/licenses/FFmpeg-LGPL-2.1.txt`.

FFmpeg is unmodified. Its source is at https://github.com/FFmpeg/FFmpeg/tree/n6.0.1, and `scripts/build-audio-decoders.sh` is everything needed to rebuild the decoder, or to replace it with your own version.
